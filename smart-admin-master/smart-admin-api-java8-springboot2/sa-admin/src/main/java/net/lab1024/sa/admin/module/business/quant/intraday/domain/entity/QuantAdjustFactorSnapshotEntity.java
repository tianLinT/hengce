package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 某交易日当时可获得的日线指标价到真实交易价换算快照。 */
@Data
@TableName("t_quant_adjust_factor_snapshot")
public class QuantAdjustFactorSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private Long securityId;
    private LocalDate tradeDate;
    private String priceBasis;
    private BigDecimal officialPrevClose;
    private BigDecimal referenceAdjustedClose;
    private BigDecimal conversionFactor;
    private LocalDateTime availableTime;
    private String dataSource;
    private LocalDateTime createTime;
}
