\connect material_db
BEGIN;
CREATE TABLE IF NOT EXISTS stock_reservation (
 id BIGSERIAL PRIMARY KEY, wo_no VARCHAR(40) NOT NULL, material_code VARCHAR(40) NOT NULL,
 warehouse_code VARCHAR(40) NOT NULL, reserved_qty NUMERIC(12,4) NOT NULL CHECK (reserved_qty >= 0),
 remaining_qty NUMERIC(12,4) NOT NULL CHECK (remaining_qty >= 0),
 created_at TIMESTAMP NOT NULL DEFAULT now(), updated_at TIMESTAMP NOT NULL DEFAULT now(),
 UNIQUE (wo_no, material_code, warehouse_code)
);
ALTER TABLE stock_transaction ADD COLUMN IF NOT EXISTS warehouse_code VARCHAR(40);
ALTER TABLE replenish_alert ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT now();
UPDATE material_issue SET status = CASE status WHEN '草稿' THEN '新建' WHEN '待审批' THEN '已提交' ELSE status END;
COMMIT;
