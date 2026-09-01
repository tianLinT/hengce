-- P0-C 历史股票池与可交易性升级
-- MySQL 8.x / smart_admin_v3

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security_status_history` (
  `status_id` bigint NOT NULL AUTO_INCREMENT COMMENT '状态历史ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `effective_start_date` date NOT NULL COMMENT '状态生效日期',
  `effective_end_date` date DEFAULT NULL COMMENT '状态失效日期，空表示当前有效',
  `listed_flag` tinyint(1) NOT NULL DEFAULT 1 COMMENT '当期是否上市',
  `st_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '当期是否ST/退市整理',
  `security_name` varchar(100) DEFAULT NULL COMMENT '当期证券简称',
  `status_source` varchar(32) NOT NULL COMMENT 'MASTER_SYNC/BASELINE_CURRENT/MANUAL',
  `reliable_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否来自当日可靠状态源',
  `status_note` varchar(500) DEFAULT NULL COMMENT '状态说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`status_id`),
  UNIQUE KEY `uk_quant_security_status_start` (`security_id`, `effective_start_date`),
  KEY `idx_quant_security_status_range` (`effective_start_date`, `effective_end_date`, `listed_flag`, `st_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='证券上市与ST状态有效期历史';

-- 部署日只能确认“当前看到的状态”，不能伪装成历史真实状态，因此 reliable_flag=0。
-- 下一次执行“同步主数据”后，同日记录会由后端更新为 MASTER_SYNC/reliable_flag=1。
INSERT INTO `t_quant_security_status_history`
(`security_id`, `effective_start_date`, `effective_end_date`, `listed_flag`, `st_flag`, `security_name`,
 `status_source`, `reliable_flag`, `status_note`, `create_time`, `update_time`)
SELECT s.security_id, CURRENT_DATE, NULL, IFNULL(s.listed_flag, 1),
       CASE WHEN s.security_type = 'STOCK' AND
          (UPPER(TRIM(s.security_name)) LIKE 'ST%' OR UPPER(TRIM(s.security_name)) LIKE '*ST%'
           OR UPPER(TRIM(s.security_name)) LIKE 'S*ST%' OR s.security_name LIKE '%退%')
         THEN 1 ELSE 0 END,
       s.security_name, 'BASELINE_CURRENT', 0, '部署日当前状态基线，不代表历史状态', NOW(), NOW()
FROM t_quant_security s
WHERE NOT EXISTS (
  SELECT 1 FROM t_quant_security_status_history h
  WHERE h.security_id = s.security_id AND h.effective_start_date = CURRENT_DATE
);
