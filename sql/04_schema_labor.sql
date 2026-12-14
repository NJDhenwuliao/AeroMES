-- ============================================================
-- labor_db  —— schema 初始化
-- 生成顺序：01 order -> 02 material -> 03 process -> 04 labor -> 05 board
-- 说明：跨库只存编码、不建外键；同库内保留外键用于数据完整性
-- ============================================================
SET client_encoding = 'UTF8';
SET TIME ZONE 'Asia/Shanghai';

DROP DATABASE IF EXISTS labor_db;
CREATE DATABASE labor_db WITH ENCODING 'UTF8' TEMPLATE template0;
\connect labor_db

-- 人员台账
CREATE TABLE worker (
  id BIGSERIAL PRIMARY KEY,
  emp_no VARCHAR(20) NOT NULL UNIQUE,          -- 工号
  emp_name VARCHAR(40) NOT NULL,
  team VARCHAR(40),                            -- 班组
  skill_grade VARCHAR(20),                     -- 技能等级
  skills VARCHAR(120),
  certificate VARCHAR(80),                     -- 持证情况
  rated_hours NUMERIC(4,1) DEFAULT 8,          -- 额定工时
  loaded_hours NUMERIC(4,1) DEFAULT 0,         -- 已排负荷
  on_duty BOOLEAN DEFAULT TRUE,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 派工关联  ← 操作契约 C-17 要求的 Assignment 实例
CREATE TABLE assignment (
  id BIGSERIAL PRIMARY KEY,
  wo_no VARCHAR(40), op_seq INT,
  emp_no VARCHAR(20),
  plan_start TIMESTAMP, plan_end TIMESTAMP,    -- 计划起止
  assign_qty INT,                              -- 派工数量
  shift VARCHAR(20),                           -- 班次
  status VARCHAR(20) DEFAULT '已派工',
  created_at TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 打卡记录  ← UML「打卡记录」
CREATE TABLE punch_record (
  id BIGSERIAL PRIMARY KEY,
  labor_no VARCHAR(40),
  punch_type VARCHAR(10) NOT NULL,             -- 开工/完工
  punch_time TIMESTAMP NOT NULL,               -- 打卡时刻
  punch_point VARCHAR(40),                       -- 打卡点
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工时记录  ← UML「工时记录」
CREATE TABLE labor_record (
  id BIGSERIAL PRIMARY KEY,
  labor_no  VARCHAR(40) NOT NULL UNIQUE,       -- 记录号
  work_date DATE NOT NULL,
  emp_no VARCHAR(20), emp_name VARCHAR(40),
  wo_no VARCHAR(40), op_seq INT, op_name VARCHAR(80),
  prep_hours NUMERIC(5,2) DEFAULT 0,           -- 准备工时
  run_hours  NUMERIC(5,2) DEFAULT 0,           -- 加工工时
  valid_hours NUMERIC(5,2),                    -- 有效工时
  ok_qty INT, ng_qty INT,
  shift VARCHAR(20),                           -- 班次
  status VARCHAR(20) NOT NULL,                 -- 待登记/待审核/已审核/已驳回/已结算
  abnormal_note VARCHAR(300),                  -- 异常说明
  reject_reason VARCHAR(200),
  rate NUMERIC(4,2) DEFAULT 1.0,                -- 人工费率系数（加班 1.5）
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 成本归集  ← UML「成本归集」
CREATE TABLE cost_collection (
  id BIGSERIAL PRIMARY KEY,
  collect_month VARCHAR(10),                   -- 归集月份 2026-10
  wo_no VARCHAR(40),
  labor_cost NUMERIC(12,2),                    -- 工时成本
  labor_rate NUMERIC(8,2),                      -- 人工费率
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

DROP TRIGGER IF EXISTS set_updated_at_worker ON worker;
CREATE TRIGGER set_updated_at_worker BEFORE UPDATE ON worker FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_assignment ON assignment;
CREATE TRIGGER set_updated_at_assignment BEFORE UPDATE ON assignment FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_punch_record ON punch_record;
CREATE TRIGGER set_updated_at_punch_record BEFORE UPDATE ON punch_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_labor_record ON labor_record;
CREATE TRIGGER set_updated_at_labor_record BEFORE UPDATE ON labor_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_cost_collection ON cost_collection;
CREATE TRIGGER set_updated_at_cost_collection BEFORE UPDATE ON cost_collection FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ============================================================
-- 常用查询索引
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_labor_record__emp_no_ ON labor_record (emp_no);
CREATE INDEX IF NOT EXISTS idx_labor_record__work_date_ ON labor_record (work_date);
CREATE INDEX IF NOT EXISTS idx_labor_record__status_ ON labor_record (status);

-- schema 版本记录
CREATE TABLE IF NOT EXISTS schema_version (
  id          BIGSERIAL PRIMARY KEY,
  db_name     VARCHAR(40)  NOT NULL,
  version     VARCHAR(20)  NOT NULL,
  applied_at  TIMESTAMP DEFAULT now(),
  remark      VARCHAR(200)
);
INSERT INTO schema_version (db_name, version, remark)
VALUES ('labor_db', '1.0.0', '初始建表');
