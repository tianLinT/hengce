package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 评分日点时市值；只接受未复权价格和当日已经生效的股本。 */
@Data
@TableName("t_quant_security_market_cap_snapshot")
public class QuantSecurityMarketCapSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long marketCapSnapshotId;
    private Long securityId;
    private LocalDate tradeDate;
    private LocalDate shareEffectiveDate;
    private BigDecimal totalShares;
    private BigDecimal floatShares;
    private BigDecimal rawClosePrice;
    private BigDecimal totalMarketValue;
    private BigDecimal floatMarketValue;
    private String dataSource;
    private String priceBasis;
    private Boolean reliableFlag;
    private String qualityMessage;
    private LocalDateTime sourceFetchTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
