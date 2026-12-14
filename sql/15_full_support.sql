\connect labor_db
BEGIN;
-- 与已有登录账号对应的课程演示人员，其他历史人员的资格有效期由台账维护。
INSERT INTO worker(emp_no,emp_name,team,skill_grade,skills,certificate,certificate_valid_until,workshop,rated_hours,loaded_hours,on_duty)
VALUES('EMP-0371','陈昊','机加演示班','高级技师','下料,加工,热处理,检验','课程演示资格',CURRENT_DATE+365,'W03 机加车间',8,0,true)
ON CONFLICT(emp_no) DO NOTHING;
COMMIT;
\connect board_db
BEGIN;
INSERT INTO report_template(tpl_code,tpl_name,param_def,version_no,period_type,department,formats,enabled)
VALUES('TPL-FULL-DAILY','生产综合日报','{"statRange":"日期或日期区间","workshop":"可选车间"}','V1.0','日','生产管理部','PDF,XLSX,DOCX,CSV',true),
('TPL-FULL-MONTHLY','生产综合月报','{"statRange":"YYYY-MM","workshop":"可选车间"}','V1.0','月','生产管理部','PDF,XLSX,DOCX,CSV',true)
ON CONFLICT(tpl_code) DO NOTHING;
COMMIT;
