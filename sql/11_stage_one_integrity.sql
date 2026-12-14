\connect material_db
BEGIN;
DO $$ BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_inventory_nonnegative') THEN
  ALTER TABLE inventory_item ADD CONSTRAINT ck_inventory_nonnegative
   CHECK (on_hand_qty >= 0 AND COALESCE(locked_qty, 0) >= 0 AND COALESCE(locked_qty, 0) <= on_hand_qty) NOT VALID;
 END IF;
END $$;
COMMIT;
CREATE TABLE IF NOT EXISTS material_shortage (
 wo_no VARCHAR(40) NOT NULL,
 material_code VARCHAR(40) NOT NULL,
 demand_qty NUMERIC(12,4) NOT NULL,
 available_qty NUMERIC(12,4) NOT NULL,
 shortage_qty NUMERIC(12,4) NOT NULL,
 status VARCHAR(20) NOT NULL DEFAULT '待补料',
 updated_at TIMESTAMP NOT NULL DEFAULT now(),
 PRIMARY KEY (wo_no, material_code)
);
