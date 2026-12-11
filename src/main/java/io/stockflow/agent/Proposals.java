package io.stockflow.agent;

import io.stockflow.service.OrderService;
import io.stockflow.web.Api.Fault;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static io.stockflow.web.Api.Error.*;

@Service
public class Proposals {
    public enum Kind { CLOSE_EXPIRED, RETRY_FULFILLMENT }
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final OrderService orders;

    public Proposals(JdbcTemplate db, TransactionTemplate transaction, OrderService orders) {
        this.db = db;
        this.transaction = transaction;
        this.orders = orders;
    }

    public Map<String,Object> propose(String execution, String order, String reason, Kind kind) {
        var signal = kind == Kind.CLOSE_EXPIRED ? "PAYMENT_EXPIRED" : "FULFILLMENT";
        var eligible = db.queryForObject("""
            SELECT COUNT(*) FROM orders WHERE id=?
            AND ((?='PAYMENT_EXPIRED' AND status='PENDING_PAYMENT' AND updated_at<=UTC_TIMESTAMP()-INTERVAL 30 MINUTE)
             OR (?='FULFILLMENT' AND status='PAID' AND (updated_at<=UTC_TIMESTAMP()-INTERVAL ? MINUTE OR EXISTS(
                SELECT 1 FROM abnormal_order a WHERE a.order_id=orders.id AND a.kind='FULFILLMENT_FAILED' AND a.state='OPEN'))))
            """, Long.class, order,signal,signal,io.stockflow.ops.Operations.FULFILLMENT_DELAY_MINUTES);
        if (eligible == null || eligible != 1) throw new Fault(INVALID_STATE);
        db.update("""
            INSERT INTO agent_action_proposal(id,execution_id,order_id,kind,reason,state,expires_at)
            VALUES(?,?,?,?,?,'PENDING_APPROVAL',UTC_TIMESTAMP()+INTERVAL 30 MINUTE)
            ON DUPLICATE KEY UPDATE id=id
            """, UUID.randomUUID().toString(),execution,order,kind.name(),reason);
        return db.queryForMap("SELECT id,order_id,kind,state,expires_at FROM agent_action_proposal WHERE execution_id=? AND order_id=? AND kind=?",
            execution,order,kind.name());
    }

    public List<Map<String,Object>> list(long actor, boolean staff) {
        return db.queryForList("""
            SELECT p.id,p.execution_id,p.order_id,p.kind,p.reason,p.state,p.result,p.approver,p.expires_at
            FROM agent_action_proposal p JOIN agent_execution e ON e.id=p.execution_id
            JOIN agent_session s ON s.id=e.session_id WHERE ? OR s.owner=?
            ORDER BY p.created_at DESC,p.id LIMIT 50
            """, staff,actor);
    }

    public List<Map<String,Object>> page(long actor,boolean staff,String state,int offset,int limit) {
        return db.queryForList("""
            SELECT p.id,p.execution_id,p.order_id,p.kind,p.reason,p.state,p.result,p.approver,p.expires_at
            FROM agent_action_proposal p JOIN agent_execution e ON e.id=p.execution_id
            JOIN agent_session s ON s.id=e.session_id
            WHERE (? OR s.owner=?) AND (? IS NULL OR p.state=?)
            ORDER BY p.created_at DESC,p.id LIMIT ? OFFSET ?
            """,staff,actor,state,state,limit,offset);
    }

    public Map<String,Object> decide(String id, long actor, boolean approve) {
        boolean[] attempted = {false};
        try {
            return transaction.execute(tx -> {
                var rows = db.queryForList("""
                    SELECT id,order_id,kind,state,expires_at<=UTC_TIMESTAMP() AS expired
                    FROM agent_action_proposal p WHERE id=? AND EXISTS (
                        SELECT 1 FROM agent_execution e WHERE e.id=p.execution_id AND e.state='COMPLETED') FOR UPDATE
                    """, id);
                if (rows.isEmpty()) throw new Fault(INVALID_INPUT);
                var row = rows.get(0);
                if (!"PENDING_APPROVAL".equals(row.get("state"))) throw new Fault(INVALID_STATE);
                if (Boolean.parseBoolean(String.valueOf(row.get("expired"))) || "1".equals(String.valueOf(row.get("expired")))) {
                    return update(id,actor,"EXPIRED","提案已过期");
                }
                if (!approve) return update(id,actor,"REJECTED","运营人员拒绝");
                update(id,actor,"APPROVED",null);
                update(id,actor,"EXECUTING",null);
                attempted[0] = true;
                OrderService.Action action = "CLOSE_EXPIRED".equals(row.get("kind"))
                    ? OrderService.Action.CLOSE : OrderService.Action.RETRY;
                var order = orders.transition((String)row.get("order_id"),actor,action);
                return update(id,actor,"EXECUTED",order.status().name());
            });
        } catch (RuntimeException error) {
            if (!attempted[0]) throw error;
            db.update("""
                UPDATE agent_action_proposal SET state='FAILED',approver=?,result=?
                WHERE id=? AND state='PENDING_APPROVAL'
                """, actor,error instanceof Fault fault ? fault.error.name() : "EXECUTION_FAILED",id);
            return result(id);
        }
    }

    private Map<String,Object> update(String id,long actor,String state,String result) {
        db.update("UPDATE agent_action_proposal SET state=?,approver=?,result=? WHERE id=?",state,actor,result,id);
        return result(id);
    }

    private Map<String,Object> result(String id) {
        return db.queryForMap("SELECT id,state,result,approver,order_id,kind FROM agent_action_proposal WHERE id=?",id);
    }
}

