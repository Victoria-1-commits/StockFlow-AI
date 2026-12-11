ALTER TABLE inventory ADD reserved_stock BIGINT NOT NULL DEFAULT 0 CHECK(reserved_stock >= 0),
 ADD version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE orders MODIFY status ENUM('PENDING_PAYMENT','PAID','SHIPPED','COMPLETED','CANCELLED','CLOSED') NOT NULL,
 ADD updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 ADD INDEX idx_status_age(status,updated_at,id);
UPDATE inventory i JOIN (
 SELECT oi.product_id,SUM(oi.quantity) reserved FROM order_item oi JOIN orders o ON o.id=oi.order_id
 WHERE o.status IN ('PENDING_PAYMENT','PAID') GROUP BY oi.product_id
) x ON x.product_id=i.product_id SET i.reserved_stock=x.reserved;
UPDATE orders SET updated_at=created_at;
CREATE TABLE order_status_history (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id CHAR(36) NOT NULL, actor BIGINT NOT NULL,
 old_status VARCHAR(24), new_status VARCHAR(24) NOT NULL, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(order_id) REFERENCES orders(id), INDEX(order_id,id)
);
INSERT INTO order_status_history(order_id,actor,new_status,created_at) SELECT id,user_id,status,updated_at FROM orders;
INSERT INTO sys_role VALUES ('OPERATOR'),('VIEWER');
INSERT INTO sys_permission VALUES ('OPS_READ'),('OPS_WRITE');
INSERT INTO sys_role_permission VALUES ('ADMIN','OPS_READ'),('ADMIN','OPS_WRITE'),('OPERATOR','OPS_READ'),
 ('OPERATOR','OPS_WRITE'),('OPERATOR','FULFILL'),('VIEWER','OPS_READ');
CREATE TABLE abnormal_order (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, fingerprint VARCHAR(100) NOT NULL UNIQUE,
 order_id CHAR(36), product_id BIGINT, kind VARCHAR(32) NOT NULL, risk VARCHAR(12) NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'OPEN', resolution VARCHAR(100),
 detected_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), INDEX(state,detected_at,id)
);
CREATE TABLE agent_session (
 id CHAR(36) PRIMARY KEY, owner BIGINT NOT NULL, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(owner) REFERENCES sys_user(id), INDEX(owner,created_at)
);
CREATE TABLE agent_execution (
 id CHAR(36) PRIMARY KEY, session_id CHAR(36) NOT NULL, mode VARCHAR(12) NOT NULL, state VARCHAR(16) NOT NULL,
 elapsed_ms BIGINT, report TEXT, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(session_id) REFERENCES agent_session(id), INDEX(session_id,created_at,id)
);
CREATE TABLE agent_message (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id CHAR(36) NOT NULL, execution_id CHAR(36) NOT NULL,
 role VARCHAR(12) NOT NULL, content TEXT NOT NULL, FOREIGN KEY(session_id) REFERENCES agent_session(id),
 FOREIGN KEY(execution_id) REFERENCES agent_execution(id), INDEX(session_id,id)
);
CREATE TABLE agent_tool_call (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, execution_id CHAR(36) NOT NULL, tool VARCHAR(48) NOT NULL,
 parameters VARCHAR(300) NOT NULL, state VARCHAR(16) NOT NULL, elapsed_ms BIGINT NOT NULL, evidence TEXT NOT NULL,
 FOREIGN KEY(execution_id) REFERENCES agent_execution(id), INDEX(execution_id,id)
);
CREATE TABLE agent_action_proposal (
 id CHAR(36) PRIMARY KEY, execution_id CHAR(36) NOT NULL, order_id CHAR(36) NOT NULL, kind VARCHAR(32) NOT NULL,
 reason VARCHAR(300) NOT NULL, state VARCHAR(24) NOT NULL, approver BIGINT, result VARCHAR(100),
 expires_at TIMESTAMP(6) NOT NULL, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(execution_id) REFERENCES agent_execution(id), FOREIGN KEY(order_id) REFERENCES orders(id),
 UNIQUE KEY(execution_id,order_id,kind), INDEX(state,expires_at)
);
