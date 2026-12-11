package io.stockflow.ops;

import io.stockflow.web.Api.Fault;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static io.stockflow.web.Api.Error.*;

@Service
@EnableScheduling
public class Operations {
    public static final int FULFILLMENT_DELAY_MINUTES=24*60;
    private final JdbcTemplate db;

    public Operations(JdbcTemplate db) {
        this.db = db;
    }

    public List<Map<String,Object>> history(String order) {
        return db.queryForList("SELECT old_status,new_status,actor,created_at FROM order_status_history WHERE order_id=? ORDER BY id DESC LIMIT 30", order);
    }

    public List<Map<String,Object>> inventory(Long product) {
        return inventoryPage(product,0,30);
    }

    public List<Map<String,Object>> inventoryPage(Long product,int offset,int limit) {
        return db.queryForList("""
            SELECT p.id,p.sku,p.name,i.available_stock,i.reserved_stock,i.version,i.available_stock<=5 AS low_stock
            FROM inventory i JOIN product p ON p.id=i.product_id
            WHERE (? IS NULL OR p.id=?) ORDER BY i.available_stock,p.id LIMIT ? OFFSET ?
            """, product,product,limit,offset);
    }

    public List<Map<String,Object>> anomalies(Boolean today) {
        return db.queryForList("""
            SELECT id,order_id,product_id,kind,risk,state,resolution,detected_at FROM abnormal_order
            WHERE state='OPEN' AND (? = 0 OR detected_at >= UTC_DATE())
            ORDER BY FIELD(risk,'HIGH','MEDIUM','LOW'),detected_at DESC,id DESC LIMIT 30
            """, Boolean.TRUE.equals(today));
    }

    public List<Map<String,Object>> anomalyPage(String kind,int offset,int limit) {
        return db.queryForList("""
            SELECT id,order_id,product_id,kind,risk,state,resolution,detected_at FROM abnormal_order
            WHERE state='OPEN' AND (? IS NULL OR kind=?)
            ORDER BY FIELD(risk,'HIGH','MEDIUM','LOW'),detected_at DESC,id DESC LIMIT ? OFFSET ?
            """,kind,kind,limit,offset);
    }

    public List<Map<String,Object>> statistics(int hours) {
        return db.queryForList("""
            SELECT status,COUNT(*) AS orders FROM orders
            WHERE created_at >= UTC_TIMESTAMP() - INTERVAL ? HOUR GROUP BY status ORDER BY status
            """, hours);
    }

    public List<Map<String,Object>> sales(int hours) {
        return db.queryForList("""
            SELECT oi.product_id,SUM(oi.quantity) AS units FROM order_item oi JOIN orders o ON o.id=oi.order_id
            WHERE o.status IN ('PAID','SHIPPED','COMPLETED') AND o.created_at >= UTC_TIMESTAMP() - INTERVAL ? HOUR
            GROUP BY oi.product_id ORDER BY units DESC,oi.product_id LIMIT 30
            """, hours);
    }

    public Map<String,Object> dashboard() {
        return Map.of("today", count("SELECT COUNT(*) FROM orders WHERE created_at>=UTC_DATE()"),
            "pending", count("SELECT COUNT(*) FROM orders WHERE status='PAID'"),
            "abnormal", count("SELECT COUNT(*) FROM abnormal_order WHERE state='OPEN'"),
            "lowStock", count("SELECT COUNT(*) FROM inventory WHERE available_stock<=5"),
            "approvals", count("SELECT COUNT(*) FROM agent_action_proposal WHERE state='PENDING_APPROVAL' AND expires_at>UTC_TIMESTAMP()"),
            "distribution", statistics(24));
    }

    private long count(String sql) {
        return Objects.requireNonNull(db.queryForObject(sql, Long.class));
    }

    @Scheduled(fixedDelayString="${OPS_SCAN_MS:60000}", initialDelay=15000)
    @Transactional
    public void scan() {
        // 先关闭已经解除的信号，再添加或重新打开本轮命中的信号。
        db.update("""
            UPDATE abnormal_order a LEFT JOIN orders o ON a.order_id=o.id
            SET a.state='RESOLVED',a.resolution='状态已变化'
            WHERE a.state='OPEN' AND ((a.kind='PAYMENT_EXPIRED' AND o.status<>'PENDING_PAYMENT')
            OR (a.kind IN ('FULFILLMENT_DELAY','FULFILLMENT_FAILED') AND o.status<>'PAID'))
            """);
        db.update("""
            UPDATE abnormal_order a JOIN orders o ON a.order_id=o.id
            SET a.state='RESOLVED',a.resolution='未达到履约延迟阈值'
            WHERE a.kind='FULFILLMENT_DELAY' AND a.state='OPEN' AND o.status='PAID'
              AND o.updated_at>UTC_TIMESTAMP()-INTERVAL ? MINUTE
            """,FULFILLMENT_DELAY_MINUTES);
        orderSignal("PAYMENT_EXPIRED", "HIGH", "PENDING_PAYMENT", 30);
        orderSignal("FULFILLMENT_DELAY", "MEDIUM", "PAID", FULFILLMENT_DELAY_MINUTES);
        db.update("""
            UPDATE abnormal_order a JOIN inventory i ON i.product_id=a.product_id
            SET a.state='RESOLVED',a.resolution='库存已补充'
            WHERE a.kind='LOW_STOCK' AND a.state='OPEN' AND i.available_stock>5
            """);
        db.update("""
            INSERT INTO abnormal_order(fingerprint,product_id,kind,risk)
            SELECT CONCAT('LOW_STOCK:',i.product_id),i.product_id,'LOW_STOCK','MEDIUM'
            FROM inventory i JOIN product p ON p.id=i.product_id WHERE i.available_stock<=5 AND p.status='ACTIVE'
            ON DUPLICATE KEY UPDATE state='OPEN',resolution=NULL
            """);
        db.update("""
            INSERT INTO abnormal_order(fingerprint,product_id,kind,risk)
            SELECT CONCAT('RESERVATION_MISMATCH:',i.product_id),i.product_id,'RESERVATION_MISMATCH','HIGH'
            FROM inventory i LEFT JOIN (
              SELECT oi.product_id,SUM(oi.quantity) expected FROM order_item oi JOIN orders o ON o.id=oi.order_id
              WHERE o.status IN ('PENDING_PAYMENT','PAID') GROUP BY oi.product_id
            ) x ON x.product_id=i.product_id WHERE i.reserved_stock<>COALESCE(x.expected,0)
            ON DUPLICATE KEY UPDATE state='OPEN',resolution=NULL
            """);
        db.update("""
            UPDATE abnormal_order a JOIN inventory i ON i.product_id=a.product_id LEFT JOIN (
              SELECT oi.product_id,SUM(oi.quantity) expected FROM order_item oi JOIN orders o ON o.id=oi.order_id
              WHERE o.status IN ('PENDING_PAYMENT','PAID') GROUP BY oi.product_id
            ) x ON x.product_id=i.product_id SET a.state='RESOLVED',a.resolution='预占账实一致'
            WHERE a.kind='RESERVATION_MISMATCH' AND a.state='OPEN' AND i.reserved_stock=COALESCE(x.expected,0)
            """);
        db.update("""
            UPDATE agent_execution SET state='FAILED', report='任务执行超时或进程已重启'
            WHERE state='RUNNING' AND created_at<=UTC_TIMESTAMP()-INTERVAL 2 MINUTE
            """);
        db.update("UPDATE agent_action_proposal SET state='EXPIRED' WHERE state='PENDING_APPROVAL' AND expires_at<=UTC_TIMESTAMP()");
    }

    private void orderSignal(String kind, String risk, String status, int minutes) {
        db.update("""
            INSERT INTO abnormal_order(fingerprint,order_id,kind,risk)
            SELECT CONCAT(?,':',id),id,?,? FROM orders WHERE status=? AND updated_at <= UTC_TIMESTAMP()-INTERVAL ? MINUTE
            ON DUPLICATE KEY UPDATE state='OPEN',resolution=NULL
            """, kind,kind,risk,status,minutes);
    }

    public void fulfillmentFailure(String order) {
        db.update("""
            INSERT INTO abnormal_order(fingerprint,order_id,kind,risk)
            SELECT CONCAT('FULFILLMENT_FAILED:',id),id,'FULFILLMENT_FAILED','HIGH'
            FROM orders WHERE id=? AND status='PAID'
            ON DUPLICATE KEY UPDATE state='OPEN',resolution=NULL
            """,order);
    }

    public void failure(String order, Long product, String kind) {
        db.update("""
            INSERT INTO abnormal_order(fingerprint,order_id,product_id,kind,risk)
            VALUES(?,?,?,?, 'HIGH') ON DUPLICATE KEY UPDATE state='OPEN',resolution=NULL
            """, kind+":"+(order == null ? product : order),order,product,kind);
    }
}


