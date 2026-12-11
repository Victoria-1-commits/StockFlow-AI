package io.stockflow.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentExecutionTest {
    private final ModelPlanner model=mock(ModelPlanner.class);
    private final RecordingDb db=new RecordingDb();
    private final AgentExecution agent=new AgentExecution(db,new ObjectMapper(),model,null,null,null,null,null);

    @Test
    void deniedProposalToolIsAuditedAndTerminatesTheRun() {
        when(model.mode()).thenReturn("REAL");
        when(model.run(anyList(),anyList(),any(),any())).thenAnswer(call -> {
            BiFunction<String,String,String> tool=call.getArgument(2);
            return tool.apply("proposeCancelExpiredOrder","{}");
        });
        agent.run(1,"test-session","Attempt to call a restricted tool",false);
        assertEquals("FAILED",db.state);
        assertEquals("unknown",db.calls.get(0).get(1));
        assertEquals("FAILED",db.calls.get(0).get(3));
        assertTrue(db.report.contains("UNKNOWN_OR_DENIED_TOOL"));
    }

    @Test
    void rejectsInvalidParametersAndStopsAtToolBudget() {
        when(model.mode()).thenReturn("REAL");
        when(model.run(anyList(),anyList(),any(),any())).thenAnswer(call -> {
            BiFunction<String,String,String> tool=call.getArgument(2);
            for(int i=0;i<13;i++) {
                assertTrue(tool.apply("getInventoryStatus","{\"skuId\":-1}").contains("TOOL_REJECTED"));
            }
            return "unreachable";
        });
        agent.run(1,"test-session","Exceed the tool budget",true);
        assertEquals(12,db.calls.size());
        assertTrue(db.calls.stream().allMatch(call -> call.get(3).equals("FAILED")));
        assertEquals("FAILED",db.state);
        assertTrue(db.report.contains("TOOL_LIMIT"));
    }

    @Test
    void providerFailureRecordsFailureWithoutSendingRawErrorToClient() {
        when(model.mode()).thenReturn("REAL");
        when(model.run(anyList(),anyList(),any(),any())).thenThrow(new IllegalStateException("private provider error"));
        agent.run(1,"test-session","Check order",true);
        assertEquals("FAILED",db.state);
        assertFalse(db.report.contains("private provider error"));
    }

    @Test
    void structuredReportAcceptsSupportedRiskAndRejectsInventedRiskCategory() {
        when(model.mode()).thenReturn("REAL");
        when(model.run(anyList(),anyList(),any(),any())).thenReturn(
            "{\"currentState\":\"No order evidence\",\"risk\":\"UNKNOWN\",\"recommendation\":\"Provide an ID\"}",
            "{\"currentState\":\"unknown\",\"risk\":\"EXTREME\",\"recommendation\":\"invalid\"}");
        agent.run(1,"test-session","Check this",true);
        assertEquals("COMPLETED",db.state);
        assertTrue(db.report.contains("UNKNOWN"));
        agent.run(1,"test-session","Check another",true);
        assertEquals("FAILED",db.state);
        assertTrue(db.report.contains("REPORT_FORMAT"));
    }

    @Test
    void toolQueryTimeoutIsRecordedSeparately() {
        when(model.mode()).thenReturn("REAL");
        var operations=mock(io.stockflow.ops.Operations.class);
        when(operations.inventory(null)).thenThrow(new org.springframework.dao.QueryTimeoutException("database detail"));
        when(model.run(anyList(),anyList(),any(),any())).thenAnswer(call -> {
            BiFunction<String,String,String> tool=call.getArgument(2);
            assertTrue(tool.apply("getInventoryStatus","{\"skuId\":0}").contains("TOOL_TIMEOUT"));
            return "{\"currentState\":\"Unavailable\",\"risk\":\"UNKNOWN\",\"recommendation\":\"Retry later\"}";
        });
        var execution=new AgentExecution(db,new ObjectMapper(),model,operations,null,null,null,null);
        execution.run(1,"test-session","Check inventory",true);
        assertEquals("TIMEOUT",db.calls.get(0).get(3));
        assertFalse(String.valueOf(db.calls.get(0).get(5)).contains("database detail"));
    }

    private static final class RecordingDb extends JdbcTemplate {
        private final List<List<Object>> calls=new ArrayList<>();
        private String state;
        private String report;

        @Override public <T> T queryForObject(String sql,Class<T> resultType,Object... params) {
            return resultType.cast(1);
        }

        @Override public List<Map<String,Object>> queryForList(String sql,Object... params) {
            if(sql.contains("JOIN agent_session")) return List.of(Map.of("state",state,"report",report));
            return List.of();
        }

        @Override public int update(String sql,Object... params) {
            if(sql.startsWith("INSERT INTO agent_tool_call")) calls.add(Arrays.asList(params));
            if(sql.startsWith("UPDATE agent_execution SET state=?")) {
                state=(String)params[0];
                report=(String)params[1];
            }
            return 1;
        }
    }
}

