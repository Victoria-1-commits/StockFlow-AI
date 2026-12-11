ALTER TABLE inventory_log ADD reserved_delta BIGINT NOT NULL DEFAULT 0;
UPDATE inventory_log SET reserved_delta=-delta WHERE reason IN ('ORDER_RESERVE','ORDER_RELEASE');
