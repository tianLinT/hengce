-- 衡策量化：分钟回放成本与路径风险指标增量
-- 先备份数据库，再由管理员人工执行；可重复执行。

SET @db_name = DATABASE();

SET @sql = (SELECT IF(EXISTS(
    SELECT 1 FROM information_schema.columns WHERE table_schema=@db_name
      AND table_name='t_quant_intraday_replay_run' AND column_name='gross_return_pct'),
    'SELECT 1',
    'ALTER TABLE t_quant_intraday_replay_run
      ADD COLUMN gross_return_pct decimal(10,4) DEFAULT NULL COMMENT ''未计滑点和费用的毛收益百分比'' AFTER close_return_pct,
      ADD COLUMN fee_cost_pct decimal(10,4) DEFAULT NULL COMMENT ''按研究基线估算的费用百分比'' AFTER gross_return_pct,
      ADD COLUMN slippage_cost_pct decimal(10,4) DEFAULT NULL COMMENT ''成交价相对原始开盘价的滑点百分比'' AFTER fee_cost_pct,
      ADD COLUMN mae_pct decimal(10,4) DEFAULT NULL COMMENT ''持有路径最大不利 excursion'' AFTER slippage_cost_pct,
      ADD COLUMN mfe_pct decimal(10,4) DEFAULT NULL COMMENT ''持有路径最大有利 excursion'' AFTER mae_pct,
      ADD COLUMN net_return_pct decimal(10,4) DEFAULT NULL COMMENT ''扣除费用后的净收益百分比'' AFTER mfe_pct'));
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
