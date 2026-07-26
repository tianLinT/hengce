package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_order")
public class QuantPaperOrderEntity {
    @TableId(type = IdType.AUTO) private Long orderId;
    private Long accountId;
    private Long planId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate signalDate;
    private LocalDate orderDate;
    private String side;
    private BigDecimal requestedQuantity;
    private BigDecimal filledQuantity;
    private String orderStatus;
    private String reason;
    private LocalDateTime createTime;
}
