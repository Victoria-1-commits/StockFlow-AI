CREATE TABLE sys_user (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, username VARCHAR(40) NOT NULL UNIQUE,
 password_hash VARCHAR(60) NOT NULL, email VARCHAR(254) NOT NULL, phone VARCHAR(11) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE sys_role (code VARCHAR(20) PRIMARY KEY);
CREATE TABLE sys_permission (code VARCHAR(30) PRIMARY KEY);
CREATE TABLE sys_user_role (
 user_id BIGINT NOT NULL REFERENCES sys_user(id), role_code VARCHAR(20) NOT NULL,
 PRIMARY KEY(user_id,role_code), FOREIGN KEY(user_id) REFERENCES sys_user(id), FOREIGN KEY(role_code) REFERENCES sys_role(code)
);
CREATE TABLE sys_role_permission (
 role_code VARCHAR(20) NOT NULL, permission_code VARCHAR(30) NOT NULL,
 PRIMARY KEY(role_code,permission_code), FOREIGN KEY(role_code) REFERENCES sys_role(code),
 FOREIGN KEY(permission_code) REFERENCES sys_permission(code)
);
CREATE TABLE product (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, sku VARCHAR(40) NOT NULL UNIQUE, name VARCHAR(120) NOT NULL,
 description VARCHAR(1000) NOT NULL, price DECIMAL(12,2) NOT NULL CHECK(price >= 0),
 status ENUM('ACTIVE','INACTIVE') NOT NULL DEFAULT 'INACTIVE',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 INDEX idx_product_status_id(status,id), INDEX idx_product_name(name,id)
);
CREATE TABLE inventory (
 product_id BIGINT PRIMARY KEY, available_stock BIGINT NOT NULL CHECK(available_stock >= 0),
 FOREIGN KEY(product_id) REFERENCES product(id)
);
CREATE TABLE orders (
 id CHAR(36) PRIMARY KEY, user_id BIGINT NOT NULL, request_key VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) NOT NULL, total DECIMAL(18,2) NOT NULL,
 status ENUM('PENDING_PAYMENT','PAID','SHIPPED','COMPLETED','CANCELLED') NOT NULL,
 recipient VARCHAR(80) NOT NULL, address VARCHAR(255) NOT NULL, phone VARCHAR(11) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(user_id) REFERENCES sys_user(id), UNIQUE KEY uq_order_request(user_id,request_key),
 INDEX idx_order_owner_time(user_id,created_at,id), INDEX idx_order_time(created_at,id)
);
CREATE TABLE order_item (
 order_id CHAR(36) NOT NULL, product_id BIGINT NOT NULL, product_name VARCHAR(120) NOT NULL,
 unit_price DECIMAL(12,2) NOT NULL, quantity INT NOT NULL CHECK(quantity > 0),
 PRIMARY KEY(order_id,product_id), FOREIGN KEY(order_id) REFERENCES orders(id),
 FOREIGN KEY(product_id) REFERENCES product(id)
);
CREATE TABLE inventory_log (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL, order_id CHAR(36),
 actor BIGINT NOT NULL, delta BIGINT NOT NULL, reason VARCHAR(24) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY(product_id) REFERENCES product(id), FOREIGN KEY(order_id) REFERENCES orders(id),
 FOREIGN KEY(actor) REFERENCES sys_user(id), INDEX idx_inventory_history(product_id,id)
);
CREATE TABLE audit_log (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, actor BIGINT, roles VARCHAR(120) NOT NULL,
 action VARCHAR(40) NOT NULL, resource VARCHAR(40) NOT NULL, resource_id VARCHAR(80),
 request_id CHAR(36) NOT NULL, outcome VARCHAR(12) NOT NULL, failure VARCHAR(50),
 elapsed_ms BIGINT NOT NULL, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX idx_audit_actor(actor,created_at,id), INDEX idx_audit_action(action,created_at,id),
 INDEX idx_audit_time(created_at,id)
);
INSERT INTO sys_role VALUES ('USER'),('ADMIN'),('AUDITOR');
INSERT INTO sys_permission VALUES ('MANAGE_USERS'),('MANAGE_PRODUCTS'),('MANAGE_STOCK'),('FULFILL'),('READ_AUDIT');
INSERT INTO sys_role_permission VALUES ('ADMIN','MANAGE_USERS'),('ADMIN','MANAGE_PRODUCTS'),('ADMIN','MANAGE_STOCK'),('ADMIN','FULFILL'),('AUDITOR','READ_AUDIT');
