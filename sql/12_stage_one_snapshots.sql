\connect order_db
BEGIN;
CREATE TABLE IF NOT EXISTS work_order_snapshot (
 wo_no VARCHAR(40) PRIMARY KEY REFERENCES work_order(wo_no),
 part_version VARCHAR(20) NOT NULL,
 route_version VARCHAR(20) NOT NULL,
 bom_payload TEXT NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT now()
);
COMMIT;
