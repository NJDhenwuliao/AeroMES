-- 增量更新，不删除已有数据。以实验三状态图为状态口径。
\connect order_db
BEGIN;
UPDATE work_order SET status = CASE
 WHEN status IN ('草稿', '待开工', '待投产') THEN '拟制'
 WHEN status = '已派工' THEN '已下达'
 WHEN status IN ('加工中', '在制', '待检验', '完工待检') THEN '投产中'
 WHEN status = '已挂起' THEN '暂停'
 WHEN status = '已终止' THEN '已取消'
 ELSE status END;
UPDATE part SET status = CASE status WHEN '试制' THEN '草稿' WHEN '待审' THEN '待审核' WHEN '冻结' THEN '已冻结' ELSE status END;
CREATE TABLE IF NOT EXISTS part_revision (
 id BIGSERIAL PRIMARY KEY, part_id BIGINT NOT NULL REFERENCES part(id),
 version_no VARCHAR(20) NOT NULL, payload JSONB NOT NULL, archived_at TIMESTAMP NOT NULL DEFAULT now()
);
COMMIT;
