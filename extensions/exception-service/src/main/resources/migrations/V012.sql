-- Each inquiry already locks its parent row before checking or allocating a step.
-- Remove the wide btree key so existing steps and the primary key remain intact.
ALTER TABLE factory_evidence DROP CONSTRAINT factory_evidence_inquiry_id_tool_arguments_key;
