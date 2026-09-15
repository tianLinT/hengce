package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 历史上市、ST和退市状态的可靠覆盖诊断。 */
@Data
public class QuantSecurityStatusHistoryCoverageVO {
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer listedStockCount;
    /** 查询区间结束日前已经上市、实际需要历史状态证据的股票数。 */
    private Integer requiredStockCount;
    /** 从上市日或查询起点连续覆盖至查询结束日的股票数。 */
    private Integer coveredStockCount;
    /** 有可靠记录与查询区间重叠，但未连续覆盖完整所需区间的股票数。 */
    private Integer partialCoveredStockCount;
    /** 所需区间内完全没有可靠记录的股票数。 */
    private Integer missingStockCount;
    private Integer uncoveredStockCount;
    /** 上市日晚于查询结束日，本区间不需要状态证据的股票数。 */
    private Integer notApplicableStockCount;
    /** 数据库分批读取中断后尚未完成诊断的股票数。 */
    private Integer unqueriedStockCount;
    private Integer reliableRecordCount;
    private Integer inferredRecordCount;
    private LocalDate earliestReliableDate;
    /** 完整连续覆盖股票数占实际需要覆盖股票数的比例。 */
    private BigDecimal coveragePct;
    /** 是否只读取到部分股票池结果。 */
    private Boolean partialResult = false;
    private Integer queriedBatchCount = 0;
    private Integer totalBatchCount = 0;
    private String message;
}
