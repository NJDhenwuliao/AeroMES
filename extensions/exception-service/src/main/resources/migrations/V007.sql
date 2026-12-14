-- pgvector must be enabled by the extension database owner before applying this migration.
create table kb_catalog(id integer primary key check(id=1),revision bigint not null default 0);
insert into kb_catalog(id) values(1);
create table kb_document(
 id uuid primary key,code varchar(60) not null unique,title varchar(160) not null,
 roles jsonb not null,warehouses jsonb not null,scope_version bigint not null default 0,
 created_by bigint not null,created_at timestamptz not null default now(),
 check(jsonb_typeof(roles)='array' and jsonb_array_length(roles)>0),check(jsonb_typeof(warehouses)='array')
);
create table kb_revision(
 id uuid primary key,
 document_id uuid not null references kb_document(id),label varchar(40) not null,
 filename varchar(160) not null,content text not null,content_hash varchar(64) not null,
 effective_from date not null,effective_until date,
 status varchar(24) not null check(status in ('DRAFT','INDEXING','INDEX_FAILED','INDEXED','PUBLISHED','SUPERSEDED','WITHDRAWN')),
 version bigint not null default 0,index_lease uuid,index_until timestamptz,index_model varchar(100),message varchar(500),
 created_by bigint not null,published_by bigint,created_at timestamptz not null default now(),published_at timestamptz,
 unique(document_id,label),check(effective_until is null or effective_until>effective_from),check(length(content)<=40000)
);
create unique index kb_one_published on kb_revision(document_id) where status='PUBLISHED';
create table kb_chunk(
 id uuid primary key,revision_id uuid not null references kb_revision(id),ordinal integer not null,
 section varchar(240) not null,start_offset integer not null,end_offset integer not null,
 content text not null,content_hash varchar(64) not null,search_text text not null,
 embedding public.vector(512) not null,unique(revision_id,ordinal),check(end_offset>start_offset)
);
create index kb_chunk_revision on kb_chunk(revision_id);
create index kb_chunk_terms on kb_chunk using gin(to_tsvector('simple',search_text));
create table kb_command(
 request_id uuid primary key,actor_id bigint not null,input_hash varchar(64) not null,
 result jsonb not null,created_at timestamptz not null default now()
);
create table kb_audit(
 id bigint generated always as identity primary key,document_id uuid references kb_document(id),revision_id uuid references kb_revision(id),
 actor_id bigint not null,action varchar(30) not null,reason varchar(500) not null,created_at timestamptz not null default now()
);
alter table agent_run add column parent_run_id uuid references agent_run(id);
create index agent_question_history on agent_run(parent_run_id,created_at,id) where parent_run_id is not null;
