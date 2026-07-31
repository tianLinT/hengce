package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 某次盘中分析使用的分钟特征快照。 */
@Data
@TableName("t_quant_intraday_feature_snapshot")
public class QuantIntradayFeatureSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long featureSnapshotId;
    private Long employeeId;
    private Long securityId;
    private Long configId;
    private LocalDateTime capturedAt;
    private LocalDateTime barTime;
    private Integer barCount;
    private BigDecimal vwap;
    private BigDecimal ema5;
    private BigDecimal ema10;
    private BigDecimal momentum3Pct;
    private BigDecimal momentum6Pct;
    private BigDecimal volumeRatio;
    private BigDecimal priceToVwapPct;
    private Integer intradayScore;
    private String qualityStatus;
    private String featureJson;
    private LocalDateTime createTime;
}

