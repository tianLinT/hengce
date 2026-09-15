package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 截止指定日期的财务数据新鲜度、字段完整度和行业覆盖审计。 */
@Data
public class QuantFinancialDataAuditVO {

    private LocalDate cutoffDate;
    private Integer listedStockCount = 0;
    private Integer usableStockCount = 0;
    private BigDecimal usableCoveragePct = BigDecimal.ZERO;
    private Integer freshnessMaxAgeDays = 450;
    private LocalDate freshnessCutoffDate;
    private Integer freshStockCount = 0;
    private BigDecimal freshCoveragePct = BigDecimal.ZERO;
    private Integer totalFieldCount = 7;
    private Integer minimumCompleteFieldCount = 5;
    private Integer completeStockCount = 0;
    private BigDecimal completeCoveragePct = BigDecimal.ZERO;
    private BigDecimal averageFieldCompletenessPct = BigDecimal.ZERO;
    private Integer classifiedStockCount = 0;
    private BigDecimal classifiedStockCoveragePct = BigDecimal.ZERO;
    private BigDecimal minimumIndustryCoveragePct = new BigDecimal("70.00");
    private Integer auditedIndustryCount = 0;
    private Integer qualifiedIndustryCount = 0;
    private BigDecimal qualifiedIndustryCoveragePct = BigDecimal.ZERO;
    /** AVAILABLE / PARTIAL / INSUFFICIENT / ERROR。 */
    private String status;
    private String note;
    /** 读取失败的审计项；空集合表示所有审计项均成功读取。 */
    private List<String> failedChecks = new ArrayList<>();
    private List<IndustryCoverageVO> weakIndustries = new ArrayList<>();

    @Data
    public static class IndustryCoverageVO {
        private String industryName;
        private Integer listedStockCount;
        private Integer usableStockCount;
        private BigDecimal usableCoveragePct;
    }
}
