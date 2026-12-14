ALTER TABLE terminal_command ADD COLUMN linkage_checked_at timestamptz;
ALTER TABLE exception_case ADD COLUMN resolution_code varchar(30);
ALTER TABLE exception_case ADD COLUMN attention_level integer NOT NULL DEFAULT 0;
ALTER TABLE exception_case ADD COLUMN escalated_at timestamptz;
CREATE TABLE case_attention (
 id uuid PRIMARY KEY, case_id uuid NOT NULL REFERENCES exception_case(id), level integer NOT NULL,
 message varchar(500) NOT NULL, created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(case_id,level)
);
CREATE TABLE analysis_job (
 id uuid PRIMARY KEY, command_id uuid NOT NULL REFERENCES terminal_command(id), actor_id bigint NOT NULL,
 command_version bigint NOT NULL, case_version bigint, question varchar(1000) NOT NULL,
 status varchar(20) NOT NULL CHECK(status IN ('QUEUED','RUNNING','COMPLETED','FAILED','INTERRUPTED')),
 snapshot jsonb, snapshot_hash varchar(64), result jsonb, message varchar(500),
 created_at timestamptz NOT NULL DEFAULT now(), completed_at timestamptz,
 adopted_at timestamptz, adopted_by bigint, adopted_text varchar(500)
);
CREATE UNIQUE INDEX ix_analysis_active ON analysis_job(command_id) WHERE status IN ('QUEUED','RUNNING');
CREATE INDEX ix_analysis_command ON analysis_job(command_id,created_at DESC,id DESC);
ALTER TABLE case_action ADD COLUMN analysis_id uuid REFERENCES analysis_job(id);
CREATE TABLE operating_procedure (
 code varchar(40) NOT NULL, version varchar(20) NOT NULL, title varchar(100) NOT NULL,
 applies_to jsonb NOT NULL, keywords text NOT NULL, content text NOT NULL,
 effective_from date NOT NULL, active boolean NOT NULL DEFAULT true,
 PRIMARY KEY(code,version)
);
CREATE UNIQUE INDEX ix_procedure_active ON operating_procedure(code) WHERE active;
CREATE INDEX ix_procedure_text ON operating_procedure USING gin(to_tsvector('simple',keywords||' '||content));
INSERT INTO operating_procedure(code,version,title,applies_to,keywords,content,effective_from) VALUES
 ('DEMO-UNKNOWN','1.0','报工结果不确定处理','["UNKNOWN"]','unknown response timeout 回执 超时 不确定','项目演示规程，非航空行业标准。1.保留原命令及请求键。2.由原提交人或授权管理人员核对原回执。3.查无记录或权限拒绝不能证明未执行。4.禁止换键重报、放弃未知命令或手工标记成功。5.长期未明时跟进责任人并升级；不得冒用身份后台重发。','2026-11-14'),
 ('DEMO-VERSION','1.0','离线版本冲突处理','["REVIEW"]','revision conflict 版本 冲突 派工 挂起','项目演示规程，非航空行业标准。1.核对原始采集版本和当前快照。2.检查挂起、恢复、派工及数量变化。3.班组长处理原因并在异常中心认领、批准当前版本。4.由原提交人发送原命令。5.预检不等于原服务原子版本校验。','2026-11-14'),
 ('DEMO-LINKAGE','1.0','工时和进度同步核对','["LINKAGE","ACCEPTED"]','linkage labor progress 工时 进度 同步','项目演示规程，非航空行业标准。1.先确认原报工回执。2.按sourceReport核对工时来源、人员、工序和小时数。3.核对工序与工单投影当前版本、数量。4.同步延迟时等待并重新核对，禁止重复报工。5.工时落地不代表已审核结算；投影一致不代表逐消息确认。','2026-11-14'),
 ('DEMO-REVOKED','1.0','撤销报工闭环','["REVOKED"]','revocation 撤销 作废 冲回','项目演示规程，非航空行业标准。1.读取已匹配的原报工，确认revoked=true。2.确认同sourceReport工时已作废。3.确认工单投影与工序权威快照已收敛。4.认领人可按“撤销联动已核对”关闭；不能作为有效产出关闭。','2026-11-14'),
 ('DEMO-MATERIAL','1.0','缺料与开工条件核对','["MATERIAL","REJECTED"]','material shortage 缺料 领料 开工','项目演示规程，非航空行业标准。1.核对投料定额、已领数量及缺料凭证。2.联系仓库或计划员处理领料和补料安排。3.没有供应数据时不能承诺到货日期。4.条件具备后重新核对原命令；未知结果仍须遵守不确定规程。','2026-11-14');
