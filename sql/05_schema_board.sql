-- ============================================================
-- board_db  —— schema 初始化
-- 生成顺序：01 order -> 02 material -> 03 process -> 04 labor -> 05 board
-- 说明：跨库只存编码、不建外键；同库内保留外键用于数据完整性
-- ============================================================
SET client_encoding = 'UTF8';
SET TIME ZONE 'Asia/Shanghai';

DROP DATABASE IF EXISTS board_db;
CREATE DATABASE board_db WITH ENCODING 'UTF8' TEMPLATE template0;
\connect board_db

-- 看板视图  ← UML「看板视图」
CREATE TABLE board_view (
  id BIGSERIAL PRIMARY KEY,
  view_code VARCHAR(40) UNIQUE,                -- 视图编号
  view_name VARCHAR(80),
  layout VARCHAR(200),                         -- 布局
  refresh_seconds INT DEFAULT 300,              -- 刷新周期（秒）
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 看板条目  ← UML「看板条目」
CREATE TABLE board_item (
  id BIGSERIAL PRIMARY KEY,
  item_no   VARCHAR(40) NOT NULL,              -- 条目编号
  view_code VARCHAR(40),                       -- 所属视图
  dimension VARCHAR(20),                       -- 工单/车间/月份
  dimension_value VARCHAR(60),                 -- 工单号 / W03 / 2026-10
  metric_key VARCHAR(60),                      -- 统计口径：wo_in_process / otd / util_rate ...
  metric_value NUMERIC(16,4),                  -- 统计值
  refresh_time TIMESTAMP,                      -- 刷新时刻
  status VARCHAR(20),                          -- 状态（见 7.3）
  UNIQUE (view_code, dimension, dimension_value, metric_key),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 延期预警  ← UML「延期预警」
CREATE TABLE delay_alert (
  id BIGSERIAL PRIMARY KEY,
  alert_no   VARCHAR(40) NOT NULL UNIQUE,      -- 预警编号 ALT-2026-10-0007
  wo_no      VARCHAR(40) NOT NULL,
  part_name  VARCHAR(120),
  plan_end   DATE,                             -- 计划完工
  forecast_end DATE,                           -- 预测完工
  delay_days INT,                              -- 延期天数
  alert_level VARCHAR(10),                     -- 预警等级：绿/黄/橙/红
  delay_reason VARCHAR(300),                   -- 延期原因
  cause_category VARCHAR(40),                  -- 归因类别（设备产能冲突/物料缺料/…）
  progress_pct NUMERIC(6,2),
  remain_ops INT,
  owner VARCHAR(40),                           -- 责任人
  status VARCHAR(20) NOT NULL,                 -- 状态（见 7.3）
  scan_time TIMESTAMP,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 赶工措施  ← UML「赶工措施」
CREATE TABLE expedite_measure (
  id BIGSERIAL PRIMARY KEY,
  measure_no VARCHAR(40) NOT NULL UNIQUE,      -- 措施编号
  alert_no VARCHAR(40),
  wo_no VARCHAR(40),
  expedite_level VARCHAR(20),                  -- Ⅰ级/Ⅱ级/Ⅲ级
  measure_desc VARCHAR(500),                   -- 赶工措施
  extra_shift VARCHAR(20),                     -- 追加班次
  recover_days INT,                            -- 预计追回天数
  extra_cost NUMERIC(12,2),                    -- 额外成本估算
  resource_plan VARCHAR(200),                  -- 资源协调
  owner VARCHAR(40),                           -- 责任人
  expect_end DATE,                             -- 预计完工日
  approve_status VARCHAR(20) DEFAULT '待审批',   -- 待审批/已批准/已驳回
  reject_reason VARCHAR(200),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 质量统计  ← UML「质量统计」
CREATE TABLE quality_stat (
  id BIGSERIAL PRIMARY KEY,
  stat_no   VARCHAR(40) NOT NULL UNIQUE,       -- 统计编号
  stat_period VARCHAR(20) NOT NULL,            -- 统计周期 2026-10
  workshop  VARCHAR(40),
  in_qty INT, ok_qty INT, rework_qty INT, scrap_qty INT,
  pass_rate NUMERIC(6,2),                      -- 合格率
  first_pass_rate NUMERIC(6,2),                -- 一次交检合格率
  status VARCHAR(20) NOT NULL,                 -- 状态（见 7.3）
  UNIQUE (stat_period, workshop),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 不良项汇总  ← UML「不良项汇总」
CREATE TABLE defect_summary (
  id BIGSERIAL PRIMARY KEY,
  stat_no VARCHAR(40) NOT NULL,
  defect_code VARCHAR(40),                     -- 不良项代码
  defect_name VARCHAR(120),
  defect_qty INT,                              -- 不良数量
  ratio NUMERIC(6,2),                           -- 占比
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 报表模板  ← UML「报表模板」
CREATE TABLE report_template (
  id BIGSERIAL PRIMARY KEY,
  tpl_code VARCHAR(40) NOT NULL UNIQUE,        -- 模板编码
  tpl_name VARCHAR(120) NOT NULL,              -- 模板名称
  param_def VARCHAR(600),                      -- 参数定义（JSON 字符串）
  version_no VARCHAR(20),                      -- 版本号
  period_type VARCHAR(10),                     -- 日/周/月
  department VARCHAR(60), formats VARCHAR(60),
  cron_expr VARCHAR(40), enabled BOOLEAN DEFAULT TRUE,
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 数据集  ← UML「数据集」
CREATE TABLE report_dataset (
  id BIGSERIAL PRIMARY KEY,
  dataset_code VARCHAR(40),                    -- 数据集标识
  instance_no VARCHAR(40),
  fetch_condition VARCHAR(600),                -- 取数条件
  record_count INT,                             -- 记录数
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 报表实例  ← UML「报表实例」
CREATE TABLE report_instance (
  id BIGSERIAL PRIMARY KEY,
  instance_no VARCHAR(40) NOT NULL UNIQUE,     -- 实例编号
  tpl_code VARCHAR(40),
  stat_range VARCHAR(60),
  gen_time TIMESTAMP,                          -- 生成时刻
  status VARCHAR(20) NOT NULL,                 -- 状态（见 7.3）
  fail_reason VARCHAR(300),                    -- 失败原因
  retry_count INT DEFAULT 0,                   -- 重试次数
  file_format VARCHAR(10), file_size BIGINT, file_path VARCHAR(400),
  operator VARCHAR(40),
  created_at   TIMESTAMP DEFAULT now(),
  updated_at   TIMESTAMP DEFAULT now(),
  deleted      SMALLINT DEFAULT 0
);

-- 生产数据  ← UML「生产数据」（取数视图的落点，可用物化视图实现）
CREATE TABLE production_data (
  id BIGSERIAL PRIMARY KEY,
  data_source VARCHAR(60),                     -- 数据来源：order/process/labor/material
  dimension VARCHAR(40),                       -- 统计维度
  collect_time TIMESTAMP,                      -- 采集时间
  payload JSONB,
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

DROP TRIGGER IF EXISTS set_updated_at_board_view ON board_view;
CREATE TRIGGER set_updated_at_board_view BEFORE UPDATE ON board_view FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_board_item ON board_item;
CREATE TRIGGER set_updated_at_board_item BEFORE UPDATE ON board_item FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_delay_alert ON delay_alert;
CREATE TRIGGER set_updated_at_delay_alert BEFORE UPDATE ON delay_alert FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_expedite_measure ON expedite_measure;
CREATE TRIGGER set_updated_at_expedite_measure BEFORE UPDATE ON expedite_measure FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_quality_stat ON quality_stat;
CREATE TRIGGER set_updated_at_quality_stat BEFORE UPDATE ON quality_stat FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_defect_summary ON defect_summary;
CREATE TRIGGER set_updated_at_defect_summary BEFORE UPDATE ON defect_summary FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_report_template ON report_template;
CREATE TRIGGER set_updated_at_report_template BEFORE UPDATE ON report_template FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_report_dataset ON report_dataset;
CREATE TRIGGER set_updated_at_report_dataset BEFORE UPDATE ON report_dataset FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_report_instance ON report_instance;
CREATE TRIGGER set_updated_at_report_instance BEFORE UPDATE ON report_instance FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();
DROP TRIGGER IF EXISTS set_updated_at_production_data ON production_data;
CREATE TRIGGER set_updated_at_production_data BEFORE UPDATE ON production_data FOR EACH ROW EXECUTE FUNCTION trg_set_updated_at();

-- ============================================================
-- 常用查询索引
-- ============================================================
CREATE INDEX IF NOT EXISTS idx_board_item__view_code_ ON board_item (view_code);
CREATE INDEX IF NOT EXISTS idx_board_item__metric_key_ ON board_item (metric_key);
CREATE INDEX IF NOT EXISTS idx_delay_alert__status_ ON delay_alert (status);
CREATE INDEX IF NOT EXISTS idx_delay_alert__alert_level_ ON delay_alert (alert_level);
CREATE INDEX IF NOT EXISTS idx_delay_alert__wo_no_ ON delay_alert (wo_no);
CREATE INDEX IF NOT EXISTS idx_expedite_measure__alert_no_ ON expedite_measure (alert_no);
CREATE INDEX IF NOT EXISTS idx_expedite_measure__wo_no_ ON expedite_measure (wo_no);
CREATE INDEX IF NOT EXISTS idx_production_data__data_source_ ON production_data (data_source);
CREATE INDEX IF NOT EXISTS idx_production_data__collect_time_ ON production_data (collect_time);

-- schema 版本记录
CREATE TABLE IF NOT EXISTS schema_version (
  id          BIGSERIAL PRIMARY KEY,
  db_name     VARCHAR(40)  NOT NULL,
  version     VARCHAR(20)  NOT NULL,
  applied_at  TIMESTAMP DEFAULT now(),
  remark      VARCHAR(200)
);
INSERT INTO schema_version (db_name, version, remark)
VALUES ('board_db', '1.0.0', '初始建表');
