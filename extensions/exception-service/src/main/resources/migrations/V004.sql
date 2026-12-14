create table supply_analysis_job(
 id uuid primary key,lot_id uuid not null,warehouse_code varchar(40) not null,actor_id bigint not null,question varchar(1000) not null,
 status varchar(20) not null check(status in ('QUEUED','RUNNING','COMPLETED','FAILED','INTERRUPTED')),
 source_hash varchar(64),snapshot jsonb,snapshot_hash varchar(64),result jsonb,message varchar(500),
 created_at timestamptz not null default now(),completed_at timestamptz,
 adopted_at timestamptz,adopted_by bigint,adopted_text varchar(500)
);
create unique index supply_analysis_active on supply_analysis_job(lot_id) where status in ('QUEUED','RUNNING');
create index supply_analysis_history on supply_analysis_job(lot_id,created_at desc,id desc);
create index supply_analysis_actor on supply_analysis_job(actor_id) where status in ('QUEUED','RUNNING');
create table supply_review_note(
 id uuid primary key,analysis_id uuid not null unique references supply_analysis_job(id),
 lot_id uuid not null,warehouse_code varchar(40) not null,actor_id bigint not null,actor_emp varchar(40) not null,
 text varchar(500) not null,source_hash varchar(64) not null,created_at timestamptz not null default now()
);
create index supply_note_history on supply_review_note(lot_id,created_at desc,id desc);
insert into operating_procedure(code,version,title,applies_to,keywords,content,effective_from) values
 ('DEMO-SUPPLY-FREEZE','1.0','扩展批次质量冻结核对','["SUPPLY"]','supply frozen quality 冻结 解冻 质量','项目演示规程，非航空行业标准。1.以供料服务批次状态为准，投影不是库存权威。2.冻结时不得新增预留或发料，已有占用仍保留。3.授权QC核对检验和受影响工单，必要时规划释放未发量或更换批次。4.解冻须在源页面人工签认，分析或说明不解除冻结。','2026-11-14'),
 ('DEMO-SUPPLY-TRACE','1.0','预留与已发料影响追溯','["SUPPLY"]','trace reservation issue 预留 已发 追溯','项目演示规程，非航空行业标准。1.按批次区分未发占用与已发料，使用十进制数量和原单位。2.取消只释放未发量，不能回退已发实物。3.已发料去向应由QC和班组核对，本模块不自动召回。4.样本截断必须说明，汇总不等于完整清单。5.扩展供料不修改课程已领数和开工条件。','2026-11-14'),
 ('DEMO-SUPPLY-MESSAGE','1.0','供料消息与异常投影核对','["SUPPLY"]','message outbox inbox stale 同步 消息 死信 投影','项目演示规程，非航空行业标准。1.发布确认、消费入账、业务源状态分别核对。2.根据源异常版本与投影版本检查延迟，不将投影旧冻结误当成源仍冻结。3.有限重试停止后，由管理员或全厂主管确认根因再原消息重放。4.未知协议先修复再处理或留痕归档。5.不得为补同步而再次收货、检验或发料。','2026-11-14');
