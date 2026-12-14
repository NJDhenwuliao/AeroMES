create table portfolio_run(
 id uuid primary key, actor_id bigint not null,
 input_hash char(64) not null, goal varchar(500) not null,
 status varchar(16) not null check(status in ('QUEUED','RUNNING','COMPLETED','INTERRUPTED')),
 snapshot jsonb not null, result jsonb,
 created_at timestamptz not null default now(), finished_at timestamptz
);
create index portfolio_run_active on portfolio_run(actor_id) where status in ('QUEUED','RUNNING');
create index portfolio_run_history on portfolio_run(actor_id,created_at desc,id desc);
