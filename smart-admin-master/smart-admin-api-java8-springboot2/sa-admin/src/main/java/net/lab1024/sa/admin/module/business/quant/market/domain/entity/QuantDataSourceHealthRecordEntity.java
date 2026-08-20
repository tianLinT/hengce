package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外部量化数据源分钟级健康趋势记录。
 */
@Data
@TableName("t_quant_data_source_health_record")
public class QuantDataSourceHealthRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long recordId;
    private String sourceCode;
    private String sourceName;
    private String baseUrl;
    private String operation;
    private LocalDateTime bucketTime;
    private String status;
    private Long requestCount;
    private Long successCount;
    private Long failureCount;
    private Long timeoutCount;
    private Long cacheHitCount;
    private Long cacheMissCount;
    private Long fallbackCount;
    private Long totalLatencyMillis;
    private Long maxLatencyMillis;
    private Long lastLatencyMillis;
    private String lastError;
    private String note;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}