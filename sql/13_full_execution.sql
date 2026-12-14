\connect order_db
BEGIN;
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS actual_end_date date;
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS actual_progress numeric(6,2) DEFAULT 0;
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS labor_cost numeric(14,2) DEFAULT 0;
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS occupy_slot varchar(200);
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS original_priority varchar(20);
ALTER TABLE work_order ADD COLUMN IF NOT EXISTS approved_hours numeric(14,2) DEFAULT 0;
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS revision bigint NOT NULL DEFAULT 0;
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS equipment_type varchar(80);
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS hour_unit varchar(10);
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS std_hours numeric(8,3);
ALTER TABLE wo_operation ALTER COLUMN assignee_id TYPE varchar(2000);
ALTER TABLE wo_operation ALTER COLUMN assignee_name TYPE varchar(2000);
CREATE TABLE IF NOT EXISTS applied_command(command_key varchar(160) PRIMARY KEY,created_at timestamp DEFAULT now());
CREATE TABLE IF NOT EXISTS adjustment_revision(wo_no varchar(40),topic varchar(40),revision bigint NOT NULL,PRIMARY KEY(wo_no,topic));
CREATE TABLE IF NOT EXISTS operation_audit(id bigserial PRIMARY KEY, business_key varchar(80), action varchar(80), operator varchar(80), before_value jsonb, after_value jsonb, created_at timestamp DEFAULT now());
CREATE TABLE IF NOT EXISTS route_revision(id bigserial PRIMARY KEY,route_code varchar(40),version_no varchar(20),payload jsonb,created_at timestamp DEFAULT now());
COMMIT;
\connect process_db
BEGIN;
CREATE TABLE IF NOT EXISTS wo_operation (
 id bigserial PRIMARY KEY, wo_no varchar(40) NOT NULL,op_seq int NOT NULL,op_code varchar(40),op_name varchar(80),
 plan_hours numeric(8,3),std_hours numeric(8,3),hour_unit varchar(10),status varchar(20), plan_qty int,done_qty int DEFAULT 0,ok_qty int DEFAULT 0,ng_qty int DEFAULT 0,
 actual_hours numeric(8,3) DEFAULT 0,work_center varchar(60),equipment_type varchar(80),equipment_code varchar(40),tooling_code varchar(40),
 assignee_id varchar(40),assignee_name varchar(80),start_time timestamp,end_time timestamp,hold_reason varchar(300),key_op boolean DEFAULT false,
 revision bigint NOT NULL DEFAULT 0, transferred boolean NOT NULL DEFAULT false,workshop varchar(60),
 created_at timestamp DEFAULT now(),updated_at timestamp DEFAULT now(),deleted smallint DEFAULT 0,UNIQUE(wo_no,op_seq));
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS request_key varchar(80);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS emp_no varchar(40);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS disposition varchar(20);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS defect_item varchar(120);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS work_date date;
CREATE UNIQUE INDEX IF NOT EXISTS ux_report_request ON report_record(request_key) WHERE request_key IS NOT NULL;
ALTER TABLE inspection_record ADD COLUMN IF NOT EXISTS inspected_qty int;
ALTER TABLE inspection_record ADD COLUMN IF NOT EXISTS report_no varchar(40);
ALTER TABLE inspection_record ADD COLUMN IF NOT EXISTS reinspection boolean DEFAULT false;
ALTER TABLE inspection_record ADD COLUMN IF NOT EXISTS workshop varchar(60);
COMMIT;
\connect process_db
BEGIN;
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS remark varchar(300);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE report_record ADD COLUMN IF NOT EXISTS reinspection boolean DEFAULT false;
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS inspection_qty int NOT NULL DEFAULT 0;
ALTER TABLE wo_operation ADD COLUMN IF NOT EXISTS rework_pending int NOT NULL DEFAULT 0;
ALTER TABLE wo_operation ALTER COLUMN assignee_id TYPE varchar(2000);
ALTER TABLE wo_operation ALTER COLUMN assignee_name TYPE varchar(2000);
CREATE TABLE IF NOT EXISTS operation_assignment(assignment_id bigint PRIMARY KEY,wo_no varchar(40),op_seq int,emp_no varchar(40),emp_name varchar(80),assign_qty int,cancelled boolean DEFAULT false);
CREATE TABLE IF NOT EXISTS applied_command(command_key varchar(160) PRIMARY KEY,created_at timestamp DEFAULT now());
ALTER TABLE inspection_record ADD COLUMN IF NOT EXISTS rework_reported int NOT NULL DEFAULT 0;
ALTER TABLE resource_occupancy ADD COLUMN IF NOT EXISTS actual_start_time timestamp;
ALTER TABLE resource_occupancy ADD COLUMN IF NOT EXISTS released_at timestamp;
CREATE TABLE IF NOT EXISTS scrap_approval(wo_no varchar(40),op_seq int,revision bigint NOT NULL,ng_qty int NOT NULL,leader_emp_no varchar(40) NOT NULL,leader_name varchar(80),reason varchar(300),approved_at timestamp DEFAULT now(),PRIMARY KEY(wo_no,op_seq,revision));
CREATE TABLE IF NOT EXISTS schedule_revision(wo_no varchar(40) PRIMARY KEY,revision bigint NOT NULL);
COMMIT;
\connect board_db
BEGIN;
ALTER TABLE delay_alert ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE delay_alert ADD COLUMN IF NOT EXISTS forecast_basis varchar(300);
ALTER TABLE expedite_measure ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE report_instance ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE report_instance ADD COLUMN IF NOT EXISTS parameters text;
ALTER TABLE report_instance ADD COLUMN IF NOT EXISTS dataset_json text;
CREATE TABLE IF NOT EXISTS report_schedule_fire(tpl_code varchar(40),fire_at varchar(40),instance_no varchar(40),created_at timestamp DEFAULT now(),PRIMARY KEY(tpl_code,fire_at));
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS first_input_qty int;
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS first_ok_qty int;
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS source_json text;
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS audit_note varchar(300);
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS audited_by varchar(80);
ALTER TABLE quality_stat ADD COLUMN IF NOT EXISTS audited_at timestamp;
CREATE TABLE IF NOT EXISTS notification(id bigserial PRIMARY KEY,business_key varchar(80),workshop varchar(60),message varchar(400),read_at timestamp,created_at timestamp DEFAULT now());
CREATE TABLE IF NOT EXISTS notification_read(notification_id bigint,emp_no varchar(40),read_at timestamp DEFAULT now(),PRIMARY KEY(notification_id,emp_no));
COMMIT;
\connect labor_db
BEGIN;
ALTER TABLE assignment ADD COLUMN IF NOT EXISTS updated_at timestamp DEFAULT now();
ALTER TABLE worker ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE worker ADD COLUMN IF NOT EXISTS certificate_valid_until date;
ALTER TABLE assignment ADD COLUMN IF NOT EXISTS request_key varchar(80);
ALTER TABLE assignment ADD COLUMN IF NOT EXISTS planned_hours numeric(6,2);
ALTER TABLE assignment ADD COLUMN IF NOT EXISTS workshop varchar(60);
CREATE UNIQUE INDEX IF NOT EXISTS ux_assignment_request ON assignment(request_key) WHERE request_key IS NOT NULL;
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS source_report varchar(80);
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS workshop varchar(60);
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS audited_by varchar(60);
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS audited_at timestamp;
CREATE UNIQUE INDEX IF NOT EXISTS ux_labor_source ON labor_record(source_report) WHERE source_report IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_cost_month_wo ON cost_collection(collect_month,wo_no);
CREATE TABLE IF NOT EXISTS worker_audit(id bigserial PRIMARY KEY,emp_no varchar(20),operator varchar(80),action varchar(200),created_at timestamp DEFAULT now());
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS settled_by varchar(80);
ALTER TABLE labor_record ADD COLUMN IF NOT EXISTS settled_at timestamp;
CREATE TABLE IF NOT EXISTS applied_command(command_key varchar(160) PRIMARY KEY,created_at timestamp DEFAULT now());
COMMIT;
