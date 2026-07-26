package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_fill")
public class QuantPaperFillEntity {
    @TableId(type = IdType.AUTO) private Long fillId;
    private Long accountId;
    private Long orderId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate tradeDate;
    private String side;
    private BigDecimal quantity;
    private BigDecimal fillPrice;
    private BigDecimal amount;
    private BigDecimal fee;
    private BigDecimal realizedProfit;
    private LocalDateTime createTime;
}
