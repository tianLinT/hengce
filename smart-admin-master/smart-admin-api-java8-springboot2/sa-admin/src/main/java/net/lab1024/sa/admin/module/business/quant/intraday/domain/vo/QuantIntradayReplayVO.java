package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 单日分钟K顺序回放摘要。 */
@Data
public class QuantIntradayReplayVO {
    private Long runId;
    private String traceId;
    private Long priceBasisSnapshotId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate tradeDate;
    private Integer barCount;
    private Integer buySignalCount;
    private Integer reduceSignalCount;
    private Integer exitSignalCount;
    private LocalDateTime firstBuyTime;
    private BigDecimal firstBuyPrice;
    private BigDecimal closePrice;
    private BigDecimal closeReturnPct;
    private String message;
}

