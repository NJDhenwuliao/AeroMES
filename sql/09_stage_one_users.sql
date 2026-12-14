\connect order_db
BEGIN;
CREATE TABLE IF NOT EXISTS aero_user (
 id BIGSERIAL PRIMARY KEY, username VARCHAR(40) NOT NULL UNIQUE, emp_no VARCHAR(40) NOT NULL UNIQUE,
 emp_name VARCHAR(40) NOT NULL, roles VARCHAR(200) NOT NULL, workshop VARCHAR(60),
 password_salt VARCHAR(120) NOT NULL, password_hash VARCHAR(120) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT true
);
-- 课程演示账号。口令采用 PBKDF2-HMAC-SHA256、210000 轮，仅保存盐与摘要。
INSERT INTO aero_user(username,emp_no,emp_name,roles,workshop,password_salt,password_hash) VALUES
 ('admin','ADMIN','系统管理员','ADMIN','全厂','YWVyb21lcy1hZG1pbi0yMDI2','CZjlu76rzBbVFdwKV2eJMPSKwSFiB+wzjzCokGzxv2k='),
 ('hanmei','EMP-0101','韩梅','PLANNER','计划调度组','YWVyb21lcy1oYW5tZWktMjAyNg==','XOQnW9FJrNkxKAksRfEHHznBxUEDeV2sXRJbdTHqsZc='),
 ('wumin','EMP-0102','吴敏','WAREHOUSE','仓储中心','YWVyb21lcy13dW1pbi0yMDI2','Pz1USJDPCT5L+ihpKaTK2izoVnLVM5clzXk86s08uOI='),
 ('liwei','EMP-0422','李伟','TEAM_LEADER','W03 机加车间','YWVyb21lcy1saXdlaS0yMDI2','pwDGaWplLRQIO0Sdw/IA0sbpjNSv592aUdMcovrs7ME='),
 ('chenhao','EMP-0371','陈昊','OPERATOR','W03 机加车间','YWVyb21lcy1jaGVuaGFvLTIwMjY=','Kb8B8QSD/RYDRDHnGrFxp/x2/7juToDOpoM9FRX6a0k='),
 ('sunfang','EMP-0701','孙芳','QC','质量管理部','YWVyb21lcy1zdW5mYW5nLTIwMjY=','2Vvurj5LbwMQLY+j4O42cHw49n258FkipPWD65BX+4Q='),
 ('zhouli','EMP-0103','周立','SUPERVISOR','全厂','YWVyb21lcy16aG91bGktMjAyNg==','C5dyC81EYC3KQPS95Q2+mAmTwAp1kre6rOrwqyYXiKw=')
ON CONFLICT (username) DO NOTHING;
COMMIT;
