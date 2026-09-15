-- 收盘确认编排任务注册：统一执行正式候选快照、收盘研究信号和前向结果回填。
-- 脚本可重复执行；启用编排任务后停用旧的两个拆分任务，避免同一交易日重复扫描与回填。

SET @close_confirmation_class = 'net.lab1024.sa.admin.module.business.quant.decision.job.QuantDailyCloseConfirmationJob';
SET @legacy_snapshot_class = 'net.lab1024.sa.admin.module.business.quant.decision.job.QuantCandidateDailySnapshotJob';
SET @legacy_outcome_class = 'net.lab1024.sa.admin.module.business.quant.decision.job.QuantCandidateOutcomeFillJob';

SET @close_confirmation_job_id = COALESCE(
  (SELECT `job_id` FROM `t_smart_job`
   WHERE BINARY `job_class` = BINARY @close_confirmation_class LIMIT 1),
  (SELECT COALESCE(MAX(`job_id`), 0) + 1 FROM `t_smart_job`)
);

INSERT INTO `t_smart_job`
  (`job_id`,`job_name`,`job_class`,`trigger_type`,`trigger_value`,`enabled_flag`,`param`,`sort`,
   `remark`,`update_name`,`update_time`,`create_time`)
VALUES
  (@close_confirmation_job_id,'量化收盘确认编排',@close_confirmation_class,'cron','0 0 18 * * MON-FRI',1,'',11,
   '完整日K确认后依次生成A股/ETF正式候选、已启用策略收盘研究信号并回填5/10/20日结果；不连接券商',
   'system',NOW(),NOW())
ON DUPLICATE KEY UPDATE
  `job_name`=VALUES(`job_name`),`trigger_type`=VALUES(`trigger_type`),
  `trigger_value`=VALUES(`trigger_value`),`enabled_flag`=VALUES(`enabled_flag`),
  `param`=VALUES(`param`),`sort`=VALUES(`sort`),`remark`=VALUES(`remark`),
  `update_name`=VALUES(`update_name`),`update_time`=VALUES(`update_time`);

UPDATE `t_smart_job`
SET `enabled_flag`=0,
    `remark`=CONCAT(COALESCE(`remark`,''),'；已由量化收盘确认编排统一执行'),
    `update_name`='system',
    `update_time`=NOW()
WHERE BINARY `job_class` IN (BINARY @legacy_snapshot_class, BINARY @legacy_outcome_class)
  AND `enabled_flag`<>0;
