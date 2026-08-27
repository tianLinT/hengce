package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 每日数据健康快照，按 ALL/STOCK/ETF/CONVERTIBLE_BOND/INDEX 维度保存。 */
@Data
@TableName("t_quant_data_health_snapshot")
public class QuantDataHealthSnapshotEntity {

    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private LocalDate snapshotDate;
    private String securityType;
    private Integer totalCount;
    private Integer checkedCount;
    private Integer completeCount;
    private Integer missingLatestCount;
    private Integer middleGapCount;
    private Integer insufficientHistoryCount;
    private Integer anomalyCount;
    private Integer uncheckedCount;
    private BigDecimal completeRatioPct;
    private LocalDate latestQuoteDate;
    private LocalDate expectedTradeDate;
    private String sampleProblemSymbols;
    private LocalDateTime checkTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
