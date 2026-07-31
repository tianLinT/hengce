package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 标准化分钟K实体，价格、成交量和成交额均使用统一口径。 */
@Data
@TableName("t_quant_minute_bar")
public class QuantMinuteBarEntity {
    @TableId(type = IdType.AUTO)
    private Long minuteBarId;
    private Long securityId;
    private LocalDate tradeDate;
    private LocalDateTime barTime;
    private LocalDateTime barStart;
    private LocalDateTime barEnd;
    private LocalDateTime eventTime;
    private LocalDateTime availableTime;
    private LocalDateTime ingestedAt;
    private LocalDateTime completedAt;
    private String period;
    private BigDecimal openPrice;
    private BigDecimal highPrice;
    private BigDecimal lowPrice;
    private BigDecimal closePrice;
    private Long volume;
    private BigDecimal amount;
    private BigDecimal turnoverRate;
    private BigDecimal floatSharesSnapshot;
    private String priceBasis;
    private BigDecimal officialPrevClose;
    private Long adjustFactorSnapshotId;
    private String payloadHash;
    private String dataSource;
    private LocalDateTime fetchedAt;
    private Boolean completedFlag;
    private String qualityStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

