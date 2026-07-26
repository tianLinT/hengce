package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_nav")
public class QuantPaperNavEntity {
    @TableId(type = IdType.AUTO) private Long navId;
    private Long accountId;
    private LocalDate tradeDate;
    private BigDecimal availableCash;
    private BigDecimal frozenCash;
    private BigDecimal marketValue;
    private BigDecimal totalEquity;
    private BigDecimal realizedProfit;
    private BigDecimal unrealizedProfit;
    private Integer positionCount;
    private LocalDateTime createTime;
}
