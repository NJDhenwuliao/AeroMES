-- ============================================================
-- process_db  —— schema 初始化
-- 生成顺序：01 order -> 02 material -> 03 process -> 04 labor -> 05 board
-- 说明：跨库只存编码、不建外键；同库内保留外键用于数据完整性
-- ============================================================
SET client_encoding = 'UTF8';
SET TIME ZONE 'Asia/Shanghai';

DROP DATABASE IF EXISTS process_db;
CREATE DATABASE process_db WITH ENCODING 'UTF8' TEMPLATE template0;
\connect process_db

-- 报工记录  ← UML「报工记录」
CREATE TABLE report_record (
  id BIGSERIAL PRIMARY KEY,
  report_no   VARCHAR(40) NOT NULL UNIQUE,
  wo_no       VARCHAR(40) NOT NULL,
  op_seq      INT NOT NULL,
  report_qty  INT NOT NULL,                    -- 报工数量
  ok_qty      INT, ng_qty INT,
  reporter    VARCHAR(40),                     -- 报工人
  report_time TIMESTAMP,                       -- 报工时间
  prep_hours  NUMERIC(6,2), run_hours NUMERIC(6,2),
  status      VARCHAR(20) DEFAULT '已提交',
  revoked BOOLEAN DEFAULT FALSE,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 检验记录  ← UML「检验记录」
CREATE TABLE inspection_record (
  id BIGSERIAL PRIMARY KEY,
  inspect_no VARCHAR(40) NOT NULL UNIQUE,      -- 检验单号
  wo_no VARCHAR(40), op_seq INT,
  inspect_type VARCHAR(20),                    -- 检验类型：首件/专检/终检/巡检
  result VARCHAR(20),                          -- 检验结论：合格/返工/返修/报废/让步接收
  ng_qty INT DEFAULT 0,                        -- 不良数
  defect_item VARCHAR(120),                    -- 缺陷项（用于帕累托）
  inspector VARCHAR(40),
  inspect_time TIMESTAMP,
  disposition VARCHAR(20),                      -- 处置方式
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工序流转记录（OperationLog，操作契约 C-12 要求）
CREATE TABLE operation_log (
  id BIGSERIAL PRIMARY KEY,
  wo_no VARCHAR(40), op_seq INT,
  action VARCHAR(40),                          -- 开工/报工/转下道/挂起/恢复/完工
  qty INT, operator VARCHAR(40), op_time TIMESTAMP,
  remark VARCHAR(300),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 设备台账  ← UML「设备台账」
CREATE TABLE equipment_ledger (
  id BIGSERIAL PRIMARY KEY,
  equipment_code VARCHAR(40) NOT NULL UNIQUE,
  equipment_name VARCHAR(120),
  equipment_type VARCHAR(60),                  -- 设备类型
  work_center VARCHAR(40),
  workshop VARCHAR(40),                        -- 所属车间
  run_state VARCHAR(20),                       -- 运行中/空闲/升温中/校准停用
  avail_status VARCHAR(10),                    -- 可用/占用/停用
  current_wo VARCHAR(40),
  current_operator VARCHAR(40),
  since_time TIMESTAMP,
  util_rate NUMERIC(6,2) DEFAULT 0,            -- 利用率
  next_maintain DATE,                          -- 下次保养
  rated_capacity NUMERIC(10,2),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工装台账（对应原型「工装 / 量具台账」）
CREATE TABLE tooling_ledger (
  id BIGSERIAL PRIMARY KEY,
  tooling_code VARCHAR(40) UNIQUE, tooling_name VARCHAR(120),
  tooling_type VARCHAR(20),                    -- 工装夹具/辅助工装/量具
  status VARCHAR(20),                          -- 已领用/待领用/检定中
  holder VARCHAR(40), wo_no VARCHAR(40),
  location VARCHAR(60), cal_valid_until DATE,  -- 检定有效期
  use_count INT DEFAULT 0,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 资源占用单  ← UML「资源占用单」
CREATE TABLE resource_occupancy (
  id BIGSERIAL PRIMARY KEY,
  occupancy_no VARCHAR(40) NOT NULL UNIQUE,    -- 占用单号
  resource_type VARCHAR(20),                   -- 设备/工装/量具
  resource_code VARCHAR(40) NOT NULL,
  wo_no VARCHAR(40), op_seq INT,
  start_time TIMESTAMP NOT NULL,               -- 开始时间
  end_time   TIMESTAMP NOT NULL,               -- 结束时间
  occupy_type VARCHAR(20),                     -- 正常加工/加班赶工/调试试切/设备保养
  operator VARCHAR(40),
  status VARCHAR(20) NOT NULL,                 -- 状态（见 7.3）
  conflict BOOLEAN DEFAULT FALSE,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);
CREATE INDEX idx_occ_resource_time ON resource_occupancy(resource_code, start_time, end_time);

-- 占用计划  ← UML「占用计划」
CREATE TABLE occupancy_plan (
  id BIGSERIAL PRIMARY KEY,
  occupancy_no VARCHAR(40) NOT NULL,
  plan_slot VARCHAR(40),                       -- 计划时段 08:00-11:30
  occupy_capacity NUMERIC(10,2),               -- 占用产能
  purpose VARCHAR(80),                         -- 用途
  equipment_code VARCHAR(40), wo_no VARCHAR(40),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 排产计划  ← UML「排产计划」（U9 用）
CREATE TABLE production_schedule (
  id BIGSERIAL PRIMARY KEY,
  plan_version VARCHAR(20),                    -- 计划版本
  wo_no VARCHAR(40), sort_order VARCHAR(200),  -- 排产顺序
  adjust_time TIMESTAMP,                        -- 调整时间
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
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

DROP TRIGGER IF EXISTS set_updated_at_report_record ON report_record;
CREATE TRIGGER set_updated_at_report_record BEFORE UPDATE ON report_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_inspection_record ON inspection_record;
CREATE TRIGGER set_updated_at_inspection_record BEFORE UPDATE ON inspection_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_operation_log ON operation_log;
CREATE TRIGGER set_updated_at_operation_log BEFORE UPDATE ON operation_log FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_equipment_ledger ON equipment_ledger;
CREATE TRIGGER set_updated_at_equipment_ledger BEFORE UPDATE ON equipment_ledger FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_tooling_ledger ON tooling_ledger;
CREATE TRIGGER set_updated_at_tooling_ledger BEFORE UPDATE ON tooling_ledger FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_resource_occupancy ON resource_occupancy;
CREATE TRIGGER set_updated_at_resource_occupancy BEFORE UPDATE ON resource_occupancy FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_occupancy_plan ON occupancy_plan;
CREATE TRIGGER set_updated_at_occupancy_plan BEFORE UPDATE ON occupancy_plan FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_production_schedule ON production_schedule;
CREATE TRIGGER set_updated_at_production_schedule BEFORE UPDATE ON production_schedule FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ============================================================
-- 常用查询索引
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_report_record__wo_no__op_seq_ ON report_record (wo_no, op_seq);
CREATE INDEX IF NOT EXISTS idx_report_record__report_time_ ON report_record (report_time);
CREATE INDEX IF NOT EXISTS idx_inspection_record__wo_no__op_seq_ ON inspection_record (wo_no, op_seq);
CREATE INDEX IF NOT EXISTS idx_inspection_record__inspect_time_ ON inspection_record (inspect_time);
CREATE INDEX IF NOT EXISTS idx_operation_log__wo_no__op_seq_ ON operation_log (wo_no, op_seq);

-- schema 版本记录
CREATE TABLE IF NOT EXISTS schema_version (
  id          BIGSERIAL PRIMARY KEY,
  db_name     VARCHAR(40)  NOT NULL,
  version     VARCHAR(20)  NOT NULL,
  applied_at  TIMESTAMP DEFAULT now(),
  remark      VARCHAR(200)
);
INSERT INTO schema_version (db_name, version, remark)
VALUES ('process_db', '1.0.0', '初始建表');
