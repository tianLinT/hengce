package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 标的中心主数据覆盖率摘要。 */
@Data
public class SecurityCoverageVO {

    private Integer totalCount = 0;
    private Integer availableCount = 0;
    private Integer partialCount = 0;
    private Integer noCoverageCount = 0;
    private Integer pendingCount = 0;
    private BigDecimal coveragePct = BigDecimal.ZERO;
    private LocalDateTime latestMasterDataUpdateTime;
    private List<TypeCoverage> typeCoverages = new ArrayList<>();

    @Data
    public static class TypeCoverage {
        private String securityType;
        private String securityTypeLabel;
        private Integer totalCount = 0;
        private Integer availableCount = 0;
        private Integer partialCount = 0;
        private Integer noCoverageCount = 0;
        private Integer pendingCount = 0;
        private BigDecimal coveragePct = BigDecimal.ZERO;
        private LocalDateTime latestMasterDataUpdateTime;
        private String note;
    }
}
