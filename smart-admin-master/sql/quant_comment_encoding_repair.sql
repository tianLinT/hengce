-- 修复早期升级过程中因客户端字符集不一致产生的量化表中文注释乱码。
-- 仅修改表和字段注释，不修改字段类型、索引或业务数据；兼容 MySQL 5.7 和 8.0。
SET NAMES utf8mb4;

ALTER TABLE `t_quant_security`
  MODIFY COLUMN `full_kline_synced_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否完成完整前复权日K同步',
  MODIFY COLUMN `full_kline_sync_time` datetime DEFAULT NULL COMMENT '完整日K同步时间';

ALTER TABLE `t_quant_factor_config`
  COMMENT = '量化技术因子权重配置';

ALTER TABLE `t_quant_strategy_version`
  COMMENT = '量化策略配置版本';
