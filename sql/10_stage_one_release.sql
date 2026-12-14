\connect order_db
BEGIN;
CREATE TABLE IF NOT EXISTS work_order_release (
 wo_no VARCHAR(40) PRIMARY KEY,
 payload TEXT NOT NULL,
 completed BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP NOT NULL DEFAULT now(),
 completed_at TIMESTAMP
);
COMMIT;
