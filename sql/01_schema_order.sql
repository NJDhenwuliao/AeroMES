-- ============================================================
-- order_db  —— schema 初始化
-- 生成顺序：01 order -> 02 material -> 03 process -> 04 labor -> 05 board
-- 说明：跨库只存编码、不建外键；同库内保留外键用于数据完整性
-- ============================================================
SET client_encoding = 'UTF8';
SET TIME ZONE 'Asia/Shanghai';

DROP DATABASE IF EXISTS order_db;
CREATE DATABASE order_db WITH ENCODING 'UTF8' TEMPLATE template0;
\connect order_db

-- 零件分类（树形）
CREATE TABLE part_category (
  id BIGSERIAL PRIMARY KEY,
  category_code VARCHAR(40) NOT NULL UNIQUE,
  category_name VARCHAR(80) NOT NULL,
  parent_id BIGINT,
  part_count INT DEFAULT 0,
  sort_no INT DEFAULT 0,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 零件主数据  ← UML「零件主数据」
CREATE TABLE part (
  id            BIGSERIAL PRIMARY KEY,
  part_no       VARCHAR(32) NOT NULL UNIQUE,   -- 零件编码
  part_name     VARCHAR(120) NOT NULL,         -- 零件名称
  material      VARCHAR(80),                   -- 材质
  drawing_no    VARCHAR(40) NOT NULL,          -- 图号
  status        VARCHAR(20) NOT NULL,          -- 状态：草稿/待审核/已发布/已冻结/已作废
  version_no    VARCHAR(20) NOT NULL,          -- 版本号 A.3
  category_code VARCHAR(40),                   -- 所属分类（关联 part_category）
  blank_spec    VARCHAR(80),                   -- 毛坯规格
  quota_kg      NUMERIC(10,4),                 -- 材料定额 kg/件
  net_weight_kg NUMERIC(10,4),                 -- 净重 kg
  loss_rate     NUMERIC(6,4),                  -- 损耗率 0.075
  craft_type    VARCHAR(60),                   -- 制造工艺
  aircraft_type VARCHAR(40),                   -- 适用机型
  route_code    VARCHAR(40),                   -- 默认工艺路线
  effective_date DATE,
  frozen_reason VARCHAR(200),
  created_by    VARCHAR(40), created_at TIMESTAMP DEFAULT now(),
  updated_by    VARCHAR(40), updated_at TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);
CREATE UNIQUE INDEX uk_part_drawing ON part(drawing_no);

-- 零件图号  ← UML「零件图号」
CREATE TABLE part_drawing (
  id BIGSERIAL PRIMARY KEY,
  drawing_code VARCHAR(40) NOT NULL UNIQUE,    -- 图号编码
  part_id BIGINT NOT NULL REFERENCES part(id),
  project_name VARCHAR(80),                    -- 所属项目
  effective_date DATE,                          -- 生效日期
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 审核记录  ← UML「审核记录」
CREATE TABLE audit_record (
  id BIGSERIAL PRIMARY KEY,
  part_id BIGINT NOT NULL REFERENCES part(id),
  auditor VARCHAR(40),                         -- 审核人
  audit_result VARCHAR(20),                    -- 审核结论：通过/驳回
  audit_time TIMESTAMP,                        -- 审核时间
  opinion VARCHAR(300),                         -- 意见
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 销售订单  ← UML「销售订单」
CREATE TABLE sales_order (
  id BIGSERIAL PRIMARY KEY,
  order_no VARCHAR(40) NOT NULL UNIQUE,
  customer_name VARCHAR(120),
  delivery_date DATE,
  part_no VARCHAR(32), planned_qty INT,
  order_status VARCHAR(20) DEFAULT '已确认',
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 生产工单  ← UML「生产工单」
CREATE TABLE work_order (
  id BIGSERIAL PRIMARY KEY,
  wo_no            VARCHAR(40) NOT NULL UNIQUE,  -- 工单号 WO-2026-10-0143
  part_no          VARCHAR(32) NOT NULL,         -- 生产零件
  plan_qty         INT NOT NULL,                 -- 计划数量
  unit             VARCHAR(10) DEFAULT '件',
  plan_start_date  DATE,                         -- 计划开工日
  plan_end_date    DATE,                         -- 计划完工日
  status           VARCHAR(24) NOT NULL,         -- 状态（见 7.3 状态机）
  priority         VARCHAR(12) DEFAULT '中',      -- 优先级：极高/高/中/低
  workshop         VARCHAR(40),
  production_line  VARCHAR(60),
  source_order_no  VARCHAR(40),                  -- 来源生产订单
  route_code       VARCHAR(40),
  done_qty         INT DEFAULT 0,                -- 已完工数量
  current_op_seq   INT,                          -- 当前工序指针
  risk_level       VARCHAR(12) DEFAULT '绿',      -- 绿/黄/橙/红
  expedite_flag    BOOLEAN DEFAULT FALSE,        -- 赶工标记
  expedite_level   VARCHAR(20),
  remark           VARCHAR(300),
  created_by VARCHAR(40), created_at TIMESTAMP DEFAULT now(),
  updated_at TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工单工序  ← UML「工单工序」（U2 版本属性 + U5 版本属性合并）
CREATE TABLE wo_operation (
  id BIGSERIAL PRIMARY KEY,
  wo_no      VARCHAR(40) NOT NULL,
  op_seq     INT NOT NULL,                     -- 工序号 10/20/30/40/50
  op_code    VARCHAR(30),                      -- OP-CNC-MIL
  op_name    VARCHAR(80),                      -- 工序名称
  plan_hours NUMERIC(8,3),                     -- 计划工时（标准工时）
  status     VARCHAR(20) NOT NULL,             -- 待开工/已派工/加工中/待检验/已完工/已挂起/已终止
  plan_qty   INT,
  done_qty   INT DEFAULT 0,                    -- 完工数量
  ok_qty     INT DEFAULT 0,                    -- 合格数量
  ng_qty     INT DEFAULT 0,                    -- 不合格数量
  actual_hours NUMERIC(8,3) DEFAULT 0,         -- 实耗工时
  work_center VARCHAR(40),
  equipment_code VARCHAR(40),
  tooling_code  VARCHAR(40),
  assignee_id   VARCHAR(20),                   -- 派给谁
  assignee_name VARCHAR(40),
  start_time TIMESTAMP, end_time TIMESTAMP,
  hold_reason VARCHAR(200),
  key_op BOOLEAN DEFAULT FALSE,                -- 关键工序
  UNIQUE (wo_no, op_seq),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 物料清单  ← UML「物料清单」
CREATE TABLE bom_item (
  id BIGSERIAL PRIMARY KEY,
  part_no   VARCHAR(32) NOT NULL,
  material_code VARCHAR(40) NOT NULL,          -- 物料编码
  material_name VARCHAR(120),
  per_qty   NUMERIC(12,4) NOT NULL,            -- 单位用量
  unit      VARCHAR(10),                       -- 单位
  loss_rate NUMERIC(6,4) DEFAULT 0,
  material_type VARCHAR(20),                   -- 采购件/辅料/刀具
  lead_time_days INT,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 齐套检查记录  ← UML「齐套检查记录」
CREATE TABLE kit_check_record (
  id BIGSERIAL PRIMARY KEY,
  wo_no VARCHAR(40) NOT NULL,
  check_time TIMESTAMP NOT NULL,               -- 检查时间
  kit_rate NUMERIC(6,2),                       -- 齐套率
  shortage_items VARCHAR(500),                  -- 缺料项
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工艺路线  ← UML「工艺路线」
CREATE TABLE craft_route (
  id BIGSERIAL PRIMARY KEY,
  route_code VARCHAR(40) NOT NULL UNIQUE,      -- 路线编码
  route_name VARCHAR(120),
  part_category_code VARCHAR(40),              -- 适用零件分类
  part_no VARCHAR(32),                         -- 零件编码（可选）
  version_no VARCHAR(20),                      -- 版本号
  status VARCHAR(20) NOT NULL,                 -- 拟制/待审批/已生效/已停用/已废弃
  effective_date DATE,
  prepared_by VARCHAR(40), approved_by VARCHAR(40),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工艺工序  ← UML「工艺工序」
CREATE TABLE route_operation (
  id BIGSERIAL PRIMARY KEY,
  route_code VARCHAR(40) NOT NULL,
  op_seq     INT NOT NULL,                     -- 工序号（按 10 递增）
  op_code    VARCHAR(30),
  op_name    VARCHAR(80),
  work_center VARCHAR(40),
  equipment_type VARCHAR(80),                  -- 设备类型
  main_equipment VARCHAR(80),                  -- 主设备
  main_tooling   VARCHAR(80),                  -- 主要工装
  std_hours  NUMERIC(8,3),                     -- 标准工时
  hour_unit  VARCHAR(10),                      -- h/件、h/炉、h/批
  inspect_method VARCHAR(60),                  -- 检验方式
  key_op BOOLEAN DEFAULT FALSE,                -- 是否关键工序
  temp_record BOOLEAN DEFAULT FALSE,           -- 是否需温度记录
  remark VARCHAR(200),
  UNIQUE (route_code, op_seq),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 工艺评定记录  ← UML「工艺评定记录」
CREATE TABLE craft_qualification (
  id BIGSERIAL PRIMARY KEY,
  route_code VARCHAR(40) NOT NULL,
  evaluator VARCHAR(40),                       -- 评定人
  result VARCHAR(20),                          -- 评定结论
  eval_date DATE,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 设备资源  ← UML「设备资源」（工艺视角的产能主数据）
CREATE TABLE equipment_resource (
  id BIGSERIAL PRIMARY KEY,
  equipment_code VARCHAR(40) NOT NULL UNIQUE,
  equipment_name VARCHAR(120),
  equipment_type VARCHAR(80),                  -- 设备类型
  rated_capacity NUMERIC(10,2),                 -- 额定产能（h/日）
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

DROP TRIGGER IF EXISTS set_updated_at_part_category ON part_category;
CREATE TRIGGER set_updated_at_part_category BEFORE UPDATE ON part_category FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_part ON part;
CREATE TRIGGER set_updated_at_part BEFORE UPDATE ON part FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_part_drawing ON part_drawing;
CREATE TRIGGER set_updated_at_part_drawing BEFORE UPDATE ON part_drawing FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_audit_record ON audit_record;
CREATE TRIGGER set_updated_at_audit_record BEFORE UPDATE ON audit_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_sales_order ON sales_order;
CREATE TRIGGER set_updated_at_sales_order BEFORE UPDATE ON sales_order FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_work_order ON work_order;
CREATE TRIGGER set_updated_at_work_order BEFORE UPDATE ON work_order FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_wo_operation ON wo_operation;
CREATE TRIGGER set_updated_at_wo_operation BEFORE UPDATE ON wo_operation FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_bom_item ON bom_item;
CREATE TRIGGER set_updated_at_bom_item BEFORE UPDATE ON bom_item FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_kit_check_record ON kit_check_record;
CREATE TRIGGER set_updated_at_kit_check_record BEFORE UPDATE ON kit_check_record FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_craft_route ON craft_route;
CREATE TRIGGER set_updated_at_craft_route BEFORE UPDATE ON craft_route FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_route_operation ON route_operation;
CREATE TRIGGER set_updated_at_route_operation BEFORE UPDATE ON route_operation FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_craft_qualification ON craft_qualification;
CREATE TRIGGER set_updated_at_craft_qualification BEFORE UPDATE ON craft_qualification FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_equipment_resource ON equipment_resource;
CREATE TRIGGER set_updated_at_equipment_resource BEFORE UPDATE ON equipment_resource FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ============================================================
-- 常用查询索引
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_work_order__status_ ON work_order (status);
CREATE INDEX IF NOT EXISTS idx_work_order__workshop_ ON work_order (workshop);
CREATE INDEX IF NOT EXISTS idx_work_order__plan_end_date_ ON work_order (plan_end_date);
CREATE INDEX IF NOT EXISTS idx_work_order__part_no_ ON work_order (part_no);
CREATE INDEX IF NOT EXISTS idx_wo_operation__wo_no_ ON wo_operation (wo_no);
CREATE INDEX IF NOT EXISTS idx_wo_operation__status_ ON wo_operation (status);
CREATE INDEX IF NOT EXISTS idx_wo_operation__assignee_id_ ON wo_operation (assignee_id);
CREATE INDEX IF NOT EXISTS idx_wo_operation__equipment_code_ ON wo_operation (equipment_code);
CREATE INDEX IF NOT EXISTS idx_bom_item__part_no_ ON bom_item (part_no);
CREATE INDEX IF NOT EXISTS idx_bom_item__material_code_ ON bom_item (material_code);
CREATE INDEX IF NOT EXISTS idx_craft_route__status_ ON craft_route (status);
CREATE INDEX IF NOT EXISTS idx_route_operation__route_code_ ON route_operation (route_code);

-- schema 版本记录
CREATE TABLE IF NOT EXISTS schema_version (
  id          BIGSERIAL PRIMARY KEY,
  db_name     VARCHAR(40)  NOT NULL,
  version     VARCHAR(20)  NOT NULL,
  applied_at  TIMESTAMP DEFAULT now(),
  remark      VARCHAR(200)
);
INSERT INTO schema_version (db_name, version, remark)
VALUES ('order_db', '1.0.0', '初始建表');
