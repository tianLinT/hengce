-- 数据源健康趋势落库增量脚本
-- 适用：MySQL 5.7 / 8.0
-- 说明：按 source_code + operation + bucket_time 做分钟聚合，记录 AKShare/TickFlow 等数据源请求可用率、耗时、缓存、降级和失败原因。

CREATE TABLE IF NOT EXISTS t_quant_data_source_health_record (
  record_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  source_code VARCHAR(64) NOT NULL COMMENT '数据源编码，如 AKSHARE/TICKFLOW',
  source_name VARCHAR(100) DEFAULT NULL COMMENT '数据源名称',
  base_url VARCHAR(255) DEFAULT NULL COMMENT '基础地址',
  operation VARCHAR(64) NOT NULL DEFAULT 'UNKNOWN' COMMENT '操作类型，如 HEALTH/SNAPSHOT/KLINE/INSIGHT',
  bucket_time DATETIME NOT NULL COMMENT '分钟桶时间，秒和毫秒归零',
  status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT '该分钟最后状态：UP/DOWN/DISABLED/UNKNOWN',
  request_count BIGINT NOT NULL DEFAULT 0 COMMENT '请求次数',
  success_count BIGINT NOT NULL DEFAULT 0 COMMENT '成功次数',
  failure_count BIGINT NOT NULL DEFAULT 0 COMMENT '失败次数',
  timeout_count BIGINT NOT NULL DEFAULT 0 COMMENT '超时次数',
  cache_hit_count BIGINT NOT NULL DEFAULT 0 COMMENT '缓存命中次数',
  cache_miss_count BIGINT NOT NULL DEFAULT 0 COMMENT '缓存未命中次数',
  fallback_count BIGINT NOT NULL DEFAULT 0 COMMENT '降级次数',
  total_latency_millis BIGINT NOT NULL DEFAULT 0 COMMENT '总耗时毫秒',
  max_latency_millis BIGINT NOT NULL DEFAULT 0 COMMENT '最大耗时毫秒',
  last_latency_millis BIGINT DEFAULT NULL COMMENT '最近一次耗时毫秒',
  last_error VARCHAR(500) DEFAULT NULL COMMENT '最近错误信息',
  note VARCHAR(500) DEFAULT NULL COMMENT '说明',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (record_id),
  UNIQUE KEY uk_quant_ds_health_bucket (source_code, operation, bucket_time),
  KEY idx_quant_ds_health_source_time (source_code, bucket_time),
  KEY idx_quant_ds_health_bucket (bucket_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='量化数据源健康分钟趋势表';