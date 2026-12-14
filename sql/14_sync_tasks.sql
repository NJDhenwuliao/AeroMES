\connect order_db
CREATE SEQUENCE IF NOT EXISTS sync_command_version START WITH 10000000000000000;
CREATE TABLE IF NOT EXISTS sync_task(id bigserial PRIMARY KEY,task_key varchar(160) UNIQUE NOT NULL,task_type varchar(60) NOT NULL,payload text NOT NULL,status varchar(20) DEFAULT 'PENDING',attempts int DEFAULT 0,last_error varchar(500),next_retry timestamp DEFAULT now(),created_at timestamp DEFAULT now(),completed_at timestamp);
\connect material_db
CREATE SEQUENCE IF NOT EXISTS sync_command_version START WITH 10000000000000000;
CREATE TABLE IF NOT EXISTS sync_task(id bigserial PRIMARY KEY,task_key varchar(160) UNIQUE NOT NULL,task_type varchar(60) NOT NULL,payload text NOT NULL,status varchar(20) DEFAULT 'PENDING',attempts int DEFAULT 0,last_error varchar(500),next_retry timestamp DEFAULT now(),created_at timestamp DEFAULT now(),completed_at timestamp);
\connect process_db
CREATE SEQUENCE IF NOT EXISTS sync_command_version START WITH 10000000000000000;
CREATE TABLE IF NOT EXISTS sync_task(id bigserial PRIMARY KEY,task_key varchar(160) UNIQUE NOT NULL,task_type varchar(60) NOT NULL,payload text NOT NULL,status varchar(20) DEFAULT 'PENDING',attempts int DEFAULT 0,last_error varchar(500),next_retry timestamp DEFAULT now(),created_at timestamp DEFAULT now(),completed_at timestamp);
\connect labor_db
CREATE SEQUENCE IF NOT EXISTS sync_command_version START WITH 10000000000000000;
CREATE TABLE IF NOT EXISTS sync_task(id bigserial PRIMARY KEY,task_key varchar(160) UNIQUE NOT NULL,task_type varchar(60) NOT NULL,payload text NOT NULL,status varchar(20) DEFAULT 'PENDING',attempts int DEFAULT 0,last_error varchar(500),next_retry timestamp DEFAULT now(),created_at timestamp DEFAULT now(),completed_at timestamp);
\connect board_db
CREATE SEQUENCE IF NOT EXISTS sync_command_version START WITH 10000000000000000;
CREATE TABLE IF NOT EXISTS sync_task(id bigserial PRIMARY KEY,task_key varchar(160) UNIQUE NOT NULL,task_type varchar(60) NOT NULL,payload text NOT NULL,status varchar(20) DEFAULT 'PENDING',attempts int DEFAULT 0,last_error varchar(500),next_retry timestamp DEFAULT now(),created_at timestamp DEFAULT now(),completed_at timestamp);
