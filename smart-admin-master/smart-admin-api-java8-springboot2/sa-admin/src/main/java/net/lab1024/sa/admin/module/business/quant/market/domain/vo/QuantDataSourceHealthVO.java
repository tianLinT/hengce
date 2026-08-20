package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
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
    private Long avgLatencyMillis;
    private Long maxLatencyMillis;
    private Long requestCount = 0L;
    private Long timeoutCount = 0L;
    private Long cacheHitCount = 0L;
    private Long cacheMissCount = 0L;
    private Long fallbackCount = 0L;
    private BigDecimal cacheHitRatioPct = BigDecimal.ZERO;
    private Integer consecutiveFailures = 0;
    private Long successCount = 0L;
    private Long failureCount = 0L;
    private String lastError;
    private String note;
    /** 熔断状态：CLOSED/HALF_OPEN/OPEN/DISABLED。 */
    private String circuitStatus = "CLOSED";
    /** 最近一次打开熔断时间。 */
    private LocalDateTime circuitOpenedTime;
    /** 熔断预计恢复探测时间。 */
    private LocalDateTime circuitOpenUntil;
    /** 熔断原因。 */
    private String circuitReason;
    /** 熔断打开次数。 */
    private Long circuitOpenCount = 0L;
    /** 最近24小时落库趋势，表未创建时为空。 */
    private QuantDataSourceHealthTrendVO recentTrend;
}