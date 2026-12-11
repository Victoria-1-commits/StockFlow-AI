package io.stockflow.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.stockflow.mapper.CatalogMapper;
import io.stockflow.ops.Operations;
import io.stockflow.service.OrderService;
import io.stockflow.web.Api.Fault;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.tool.*;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static io.stockflow.web.Api.Error.*;

@Service
public class AgentExecution {
    private static final Pattern ORDER_ID=Pattern.compile("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    private final Semaphore slots=new Semaphore(4);
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ModelPlanner model;
    private final Operations ops;
    private final OrderService orders;
    private final CatalogMapper catalog;
    private final Proposals proposals;
    private final HealthEndpoint health;

    public AgentExecution(JdbcTemplate db,ObjectMapper json,ModelPlanner model,Operations ops,
                          OrderService orders,CatalogMapper catalog,Proposals proposals,HealthEndpoint health) {
        this.db=db; this.json=json; this.model=model; this.ops=ops; this.orders=orders;
        this.catalog=catalog; this.proposals=proposals; this.health=health;
    }

    public Map<String,Object> create(long actor) {
        String id=UUID.randomUUID().toString();
        db.update("INSERT INTO agent_session(id,owner) VALUES(?,?)",id,actor);
        return Map.of("id",id,"mode",model.mode());
    }

    public List<Map<String,Object>> sessions(long actor) {
        return db.queryForList("SELECT id,created_at FROM agent_session WHERE owner=? ORDER BY created_at DESC,id LIMIT 30",actor);
    }

    public Map<String,Object> session(long actor,String session) {
        owns(actor,session);
        return Map.of("mode",model.mode(),"messages",db.queryForList("""
            SELECT * FROM (SELECT execution_id,role,content,id FROM agent_message
            WHERE session_id=? ORDER BY id DESC LIMIT 30) x ORDER BY id
            """,session),
            "executions",db.queryForList("SELECT id,state,mode,elapsed_ms FROM agent_execution WHERE session_id=? ORDER BY created_at DESC,id LIMIT 30",session));
    }

    public Map<String,Object> execution(long actor,String id) {
        var rows=db.queryForList("""
            SELECT e.id,e.mode,e.state,e.elapsed_ms,e.report FROM agent_execution e
            JOIN agent_session s ON s.id=e.session_id WHERE e.id=? AND s.owner=?
            """,id,actor);
        if (rows.isEmpty()) throw new Fault(FORBIDDEN);
        return Map.of("execution",rows.get(0),"tools",db.queryForList(
            "SELECT tool,parameters,state,elapsed_ms,evidence FROM agent_tool_call WHERE execution_id=? ORDER BY id",id),
            "proposals",db.queryForList("SELECT id,order_id,kind,state FROM agent_action_proposal WHERE execution_id=?",id));
    }

    private void owns(long actor,String id) {
        if (!Objects.equals(1,db.queryForObject("SELECT COUNT(*) FROM agent_session WHERE id=? AND owner=?",Integer.class,id,actor))) {
            throw new Fault(FORBIDDEN);
        }
    }

    public Map<String,Object> run(long actor,String session,String question,boolean canPropose) {
        owns(actor,session);
        if (!slots.tryAcquire()) throw new Fault(DATABASE_BUSY);
        try {
            return execute(actor,session,question,canPropose);
        } finally {
            slots.release();
        }
    }

    private Map<String,Object> execute(long actor,String session,String question,boolean canPropose) {
        String id=UUID.randomUUID().toString();
        long started=System.nanoTime();
        db.update("INSERT INTO agent_execution(id,session_id,mode,state) VALUES(?,?,?,'RUNNING')",id,session,model.mode());
        var history=new ArrayList<Message>();
        var rows=db.queryForList("""
            SELECT * FROM (SELECT id,role,content FROM agent_message WHERE session_id=?
            ORDER BY id DESC LIMIT 6) x ORDER BY id
            """, session);
        for (var row:rows) {
            String content=clip((String)row.get("content"),1200);
            history.add("USER".equals(row.get("role")) ? new UserMessage(content) : new AssistantMessage(content));
        }
        saveMessage(session,id,"USER",question);
        history.add(new UserMessage(question));
        var toolkit=new AgentTools(id,actor,ops,orders,catalog,proposals,health);
        var callbacks=Arrays.stream(ToolCallbacks.from(toolkit))
            .filter(t -> canPropose || !t.getToolDefinition().name().startsWith("propose")).toList();
        var invocation=new Invocation(id,started,callbacks);
        String state="COMPLETED";
        String report;
        try {
            report=model.mode().equals("REAL") ? structuredReport(model.run(history,callbacks,invocation::call,invocation::deadline))
                : mock(question,history,invocation,canPropose);
            report=clip(report==null ? "模型未返回报告。请查看工具证据。" : report,6000);
        } catch (RuntimeException error) {
            state="FAILED";
            report=error instanceof Stop stop ? "任务中止（"+stop.getMessage()+"），可查看已完成的工具证据。"
                : "模型或工具暂不可用，可查看已完成的工具证据。";
        }
        if (state.equals("FAILED")) db.update("""
            UPDATE agent_action_proposal SET state='FAILED',result='ANALYSIS_FAILED'
            WHERE execution_id=? AND state='PENDING_APPROVAL'
            """,id);
        saveMessage(session,id,"ASSISTANT",report);
        db.update("UPDATE agent_execution SET state=?,report=?,elapsed_ms=? WHERE id=?",state,report,elapsed(started),id);
        return execution(actor,id);
    }

    private String mock(String question,List<Message> history,Invocation tools,boolean canPropose) {
        var match=ORDER_ID.matcher(question);
        String order=match.find() ? match.group() : null;
        if (order==null && question.contains("该订单")) {
            for (int i=history.size()-2; i>=0 && order==null; i--) {
                var earlier=ORDER_ID.matcher(history.get(i).getText());
                if (earlier.find()) order=earlier.group();
            }
        }
        if (order==null && (question.contains("库存") || question.toLowerCase(Locale.ROOT).contains("inventory"))) {
            String stocks=tools.call("getInventoryStatus","{\"skuId\":0}");
            tools.call("getOrderStatistics","{\"hours\":24}");
            try {
                int count=0;
                for (var row:json.readTree(stocks)) if (row.path("available_stock").asLong()>-1 &&
                    row.has("available_stock") && row.path("available_stock").asLong()<=5) count++;
                return "MOCK 库存检查。当前返回范围内有 "+count+" 项可用库存不超过 5。请结合工具中的近 24 小时已支付销量决定补货优先级。";
            } catch (java.io.IOException ex) { throw new Stop("TOOL_RESPONSE_INVALID"); }
        }
        if (order==null) {
            String anomalies=tools.call("findAbnormalOrders",question.contains("今天") ? "{\"todayOnly\":true}" : "{\"todayOnly\":false}");
            try {
                var records=json.readTree(anomalies);
                var counts=new TreeMap<String,Integer>();
                for(var record:records) counts.merge(record.path("risk").asText(),1,Integer::sum);
                if (records.isEmpty()) return "MOCK 异常排查。当前筛选范围内没有开放异常。";
                if (!records.get(0).path("order_id").isTextual()) return "MOCK 异常排查。按风险分级 "+counts+"。最高优先项关联库存，详见工具证据。";
                order=records.get(0).path("order_id").asText();
            } catch (java.io.IOException ex) { throw new Stop("TOOL_RESPONSE_INVALID"); }
        }
        try {
            String args=json.writeValueAsString(Map.of("orderId",order));
            var detail=json.readTree(tools.call("getOrderDetails",args));
            if (!detail.has("status")) return "MOCK 诊断。未能查询到订单，请检查订单 ID 和工具状态。";
            tools.call("getOrderHistory",args);
            tools.call("getFulfillmentStatus",args);
            var items=detail.path("items");
            if (!items.isEmpty()) tools.call("getInventoryStatus",json.writeValueAsString(Map.of("skuId",items.get(0).path("productId").asLong())));
            String status=detail.path("status").asText();
            String action=switch(status) {
                case "PENDING_PAYMENT" -> "proposeCancelExpiredOrder";
                case "PAID" -> "proposeRetryFulfillment";
                default -> "";
            };
            String next="按当前订单状态检查时间线。";
            if (canPropose && !action.isEmpty()) {
                var proposal=json.readTree(tools.call(action,json.writeValueAsString(Map.of(
                    "orderId",order,"reason","按已查询的订单状态申请检查超时或重试条件"))));
                next=proposal.has("id") ? "已生成待审批提案 "+proposal.path("id").asText()+"。"
                    : "当前订单未通过后端提案条件。";
            }
            return "MOCK 订单诊断。订单 "+order+" 当前为 "+status+"。请查看状态历史、履约状态和库存证据。"+next;
        } catch (java.io.IOException ex) { throw new Stop("TOOL_RESPONSE_INVALID"); }
    }

    private String structuredReport(String response) {
        if (response == null || response.length()>8000) throw new Stop("REPORT_FORMAT");
        try {
            var report=json.readTree(response);
            if (report==null || !report.path("currentState").isTextual() || !report.path("recommendation").isTextual()
                || !Set.of("HIGH","MEDIUM","LOW","UNKNOWN").contains(report.path("risk").asText())) {
                throw new Stop("REPORT_FORMAT");
            }
            return "现状："+clip(report.path("currentState").asText(),2000)
                +"\n风险："+report.path("risk").asText()
                +"\n建议："+clip(report.path("recommendation").asText(),2200);
        } catch (java.io.IOException error) {
            throw new Stop("REPORT_FORMAT");
        }
    }

    private void saveMessage(String session,String id,String role,String content) {
        db.update("INSERT INTO agent_message(session_id,execution_id,role,content) VALUES(?,?,?,?)",session,id,role,content);
    }

    private static String clip(String text,int max) {
        return text.substring(0,Math.min(text.length(),max));
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
    }

    static final class Stop extends RuntimeException {
        Stop(String code) { super(code); }
    }

    private final class Invocation {
        private final String id;
        private final long started;
        private final Map<String,ToolCallback> allowed=new HashMap<>();
        private int count;

        Invocation(String id,long started,List<ToolCallback> callbacks) {
            this.id=id;
            this.started=started;
            callbacks.forEach(t -> allowed.put(t.getToolDefinition().name(),t));
        }

        void deadline() {
            if (elapsed(started)>30000) throw new Stop("DEADLINE");
        }

        String call(String name,String args) {
            deadline();
            if (++count>12) throw new Stop("TOOL_LIMIT");
            long start=System.nanoTime();
            String state="OK";
            String result;
            String summary="{}";
            try {
                if (args==null || args.length()>2000 || !json.readTree(args).isObject()) throw new Fault(INVALID_INPUT);
                var callback=allowed.get(name);
                if (callback==null) throw new Stop("UNKNOWN_OR_DENIED_TOOL");
                var safe=json.createObjectNode();
                var params=json.readTree(args);
                for (var field:List.of("orderId","skuId","hours","todayOnly")) {
                    var value=params.path(field);
                    if (value.isNumber() || value.isBoolean() || field.equals("orderId") && ORDER_ID.matcher(value.asText()).matches()) safe.set(field,value);
                }
                summary=safe.toString();
                result=callback.call(args);
                if (result==null || result.length()>15000) throw new Stop("EVIDENCE_LIMIT");
            } catch (Exception error) {
                boolean timeout=false;
                for (Throwable cause=error; cause!=null; cause=cause.getCause()) {
                    if (cause instanceof org.springframework.dao.QueryTimeoutException ||
                        cause instanceof java.sql.SQLTimeoutException) {
                        timeout=true;
                        break;
                    }
                }
                state=timeout ? "TIMEOUT" : "FAILED";
                result="{\"error\":\""+(timeout ? "TOOL_TIMEOUT" : error instanceof Stop stop ? stop.getMessage() : "TOOL_REJECTED")+"\"}";
            }
            if (elapsed(started)>30000) {
                state="TIMEOUT";
                result="{\"error\":\"DEADLINE\"}";
            }
            db.update("INSERT INTO agent_tool_call(execution_id,tool,parameters,state,elapsed_ms,evidence) VALUES(?,?,?,?,?,?)",
                id,allowed.containsKey(name) ? name : "unknown",summary,state,elapsed(start),result);
            deadline();
            if (!allowed.containsKey(name)) throw new Stop("UNKNOWN_OR_DENIED_TOOL");
            return result;
        }
    }
}




