-- Correct the two extension warehouse labels created by the initial Windows-default decoder.
UPDATE warehouse SET name='扩展机加供料仓',workshop='W03 机加车间' WHERE code='EXT-WH-W03';
UPDATE warehouse SET name='扩展隔离演示仓',workshop='W02 装配车间' WHERE code='EXT-WH-W02';
