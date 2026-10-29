package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 评分日市值相对真实日K观察的覆盖审计。 */
@Data
public class QuantMarketCapCoverageVO {
    private boolean tableReady;
    private LocalDate rangeStart;
    private LocalDate rangeEnd;
    private Long requiredObservationCount = 0L;
    private Long reliableObservationCount = 0L;
    private Long missingObservationCount = 0L;
    private Long requiredSecurityCount = 0L;
    private Long coveredSecurityCount = 0L;
    private Long unreliableSnapshotCount = 0L;
    private Long conflictCount = 0L;
    private BigDecimal coveragePct = BigDecimal.ZERO;
    private LocalDate latestBusinessDate;
    private String message;
}
