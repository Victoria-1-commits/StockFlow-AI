SET NAMES utf8mb4;
INSERT INTO product(sku,name,description,price,status)
VALUES ('DEMO-001','演示水杯','虚构商品',19.90,'ACTIVE');
INSERT INTO inventory(product_id,available_stock) SELECT id,20 FROM product WHERE sku='DEMO-001';
