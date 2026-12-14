-- Shared departments use explicit per-employee, per-role warehouse grants.
-- Workshop operators/leaders keep their JWT workshop scope; no course user changes.
CREATE TABLE warehouse_grant(emp_no varchar(40) NOT NULL,role varchar(30) NOT NULL,warehouse_code varchar(40) NOT NULL REFERENCES warehouse(code),PRIMARY KEY(emp_no,role,warehouse_code));
INSERT INTO warehouse_grant VALUES
 ('EMP-0101','PLANNER','EXT-WH-W03'),('EMP-0101','PLANNER','EXT-WH-W02'),
 ('EMP-0102','WAREHOUSE','EXT-WH-W03'),
 ('EMP-0701','QC','EXT-WH-W03'),('EMP-0701','QC','EXT-WH-W02');
