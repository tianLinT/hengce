package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 数据源运行健康快照；用于页面排查外部行情源是否可用。 */
@Data
public class QuantDataSourceHealthVO {

    private String sourceCode;
    private String sourceName;
    private String status;
    private Boolean enabled;
    private String baseUrl;
    private String lastOperation;
    private LocalDateTime lastCheckTime;
    private LocalDateTime lastSuccessTime;
    private LocalDateTime lastFailureTime;
    private Long lastLatencyMillis;
    private Integer consecutiveFailures = 0;
    private Long successCount = 0L;
    private Long failureCount = 0L;
    private String lastError;
    private String note;
}
