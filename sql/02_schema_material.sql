-- ============================================================
-- material_db  —— schema 初始化
-- 生成顺序：01 order -> 02 material -> 03 process -> 04 labor -> 05 board
-- 说明：跨库只存编码、不建外键；同库内保留外键用于数据完整性
-- ============================================================
SET client_encoding = 'UTF8';
SET TIME ZONE 'Asia/Shanghai';

DROP DATABASE IF EXISTS material_db;
CREATE DATABASE material_db WITH ENCODING 'UTF8' TEMPLATE template0;
\connect material_db

-- 投料清单  ← UML「投料清单」
CREATE TABLE feeding_list (
  id BIGSERIAL PRIMARY KEY,
  wo_no VARCHAR(40) NOT NULL,
  material_code VARCHAR(40) NOT NULL,
  quota_qty NUMERIC(12,4),                     -- 定额用量
  issued_qty NUMERIC(12,4) DEFAULT 0,
  UNIQUE (wo_no, material_code),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 物料需求明细（UC02 展开结果落库，字段对齐操作契约 C-05 后置条件）
CREATE TABLE material_demand (
  id BIGSERIAL PRIMARY KEY,
  wo_no VARCHAR(40) NOT NULL,
  material_code VARCHAR(40) NOT NULL,
  per_qty NUMERIC(12,4),                       -- 单位用量
  loss_rate NUMERIC(6,4),
  demand_qty NUMERIC(12,4),                    -- 需求量 = per × qty × (1+loss)
  on_hand_qty NUMERIC(12,4),                   -- 现有库存
  avail_qty NUMERIC(12,4),                     -- 可用余量
  kit_flag VARCHAR(10),                        -- 齐套/偏低/缺口
  UNIQUE (wo_no, material_code),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 库存台账  ← UML「库存台账」
CREATE TABLE inventory_item (
  id BIGSERIAL PRIMARY KEY,
  material_code VARCHAR(40) NOT NULL,
  material_name VARCHAR(120),
  warehouse_code VARCHAR(40) NOT NULL,         -- 仓库编码
  on_hand_qty NUMERIC(12,4) NOT NULL,          -- 现有库存
  locked_qty  NUMERIC(12,4) DEFAULT 0,         -- 已锁定
  safety_stock NUMERIC(12,4),                  -- 安全库存
  unit VARCHAR(10), location VARCHAR(40),
  below_safety BOOLEAN DEFAULT FALSE,
  version INT DEFAULT 0,                       -- 乐观锁
  UNIQUE (material_code, warehouse_code),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 领料单  ← UML「领料单」
CREATE TABLE material_issue (
  id BIGSERIAL PRIMARY KEY,
  issue_no VARCHAR(40) NOT NULL UNIQUE,        -- 领料单号 ISS-2026-10-0337
  wo_no VARCHAR(40),
  op_seq INT,
  issuer VARCHAR(40),                          -- 领料人
  team VARCHAR(40),
  issue_date DATE,                             -- 领料日期
  warehouse_code VARCHAR(40),
  status VARCHAR(20) NOT NULL,                 -- 状态（见 7.3）
  reject_reason VARCHAR(300),                   -- 驳回原因
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 领料明细  ← UML「领料明细」
CREATE TABLE material_issue_line (
  id BIGSERIAL PRIMARY KEY,
  issue_no VARCHAR(40) NOT NULL,
  line_no INT NOT NULL,                        -- 行号
  material_code VARCHAR(40) NOT NULL,
  demand_qty NUMERIC(12,4),                    -- 本次需求
  apply_qty NUMERIC(12,4),                     -- 申请数量
  issued_qty NUMERIC(12,4) DEFAULT 0,          -- 实发数量
  available_qty NUMERIC(12,4),
  check_result VARCHAR(20),                    -- 可发/触预警/超库存
  UNIQUE (issue_no, line_no),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 库存流水
CREATE TABLE stock_transaction (
  id BIGSERIAL PRIMARY KEY,
  material_code VARCHAR(40), change_type VARCHAR(20),  -- 收料/发料/调整
  change_qty NUMERIC(12,4), before_qty NUMERIC(12,4), after_qty NUMERIC(12,4),
  ref_no VARCHAR(40), operator VARCHAR(40), op_time TIMESTAMP DEFAULT now(),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 补料预警
CREATE TABLE replenish_alert (
  id BIGSERIAL PRIMARY KEY,
  material_code VARCHAR(40), warehouse_code VARCHAR(40),
  current_qty NUMERIC(12,4), safety_qty NUMERIC(12,4),
  created_at TIMESTAMP DEFAULT now(), handled BOOLEAN DEFAULT FALSE,
  deleted      SMALLINT DEFAULT 0
);

-- ============================================================
-- updated_at 自动维护触发器（MyBatis-Plus 也会写，双保险）
-- ============================================================
CREATE OR REPLACE FUNCTION trg_set_updated_at() RETURNS trigger AS $$
BEGIN
  NEW.updated_at = now();
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS set_updated_at_feeding_list ON feeding_list;
CREATE TRIGGER set_updated_at_feeding_list BEFORE UPDATE ON feeding_list FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_material_demand ON material_demand;
CREATE TRIGGER set_updated_at_material_demand BEFORE UPDATE ON material_demand FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_inventory_item ON inventory_item;
CREATE TRIGGER set_updated_at_inventory_item BEFORE UPDATE ON inventory_item FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_material_issue ON material_issue;
CREATE TRIGGER set_updated_at_material_issue BEFORE UPDATE ON material_issue FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_material_issue_line ON material_issue_line;
CREATE TRIGGER set_updated_at_material_issue_line BEFORE UPDATE ON material_issue_line FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_stock_transaction ON stock_transaction;
CREATE TRIGGER set_updated_at_stock_transaction BEFORE UPDATE ON stock_transaction FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_replenish_alert ON replenish_alert;
CREATE TRIGGER set_updated_at_replenish_alert BEFORE UPDATE ON replenish_alert FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ============================================================
-- 常用查询索引
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_material_demand__wo_no_ ON material_demand (wo_no);
CREATE INDEX IF NOT EXISTS idx_inventory_item__material_code_ ON inventory_item (material_code);
CREATE INDEX IF NOT EXISTS idx_material_issue__status_ ON material_issue (status);
CREATE INDEX IF NOT EXISTS idx_material_issue__wo_no_ ON material_issue (wo_no);
CREATE INDEX IF NOT EXISTS idx_stock_transaction__material_code_ ON stock_transaction (material_code);
CREATE INDEX IF NOT EXISTS idx_stock_transaction__op_time_ ON stock_transaction (op_time);

-- schema 版本记录
CREATE TABLE IF NOT EXISTS schema_version (
  id          BIGSERIAL PRIMARY KEY,
  db_name     VARCHAR(40)  NOT NULL,
  version     VARCHAR(20)  NOT NULL,
  applied_at  TIMESTAMP DEFAULT now(),
  remark      VARCHAR(200)
);
INSERT INTO schema_version (db_name, version, remark)
VALUES ('material_db', '1.0.0', '初始建表');
