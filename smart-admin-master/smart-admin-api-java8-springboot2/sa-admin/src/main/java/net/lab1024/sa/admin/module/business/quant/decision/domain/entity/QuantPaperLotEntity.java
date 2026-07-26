package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_lot")
public class QuantPaperLotEntity {
    @TableId(type = IdType.AUTO) private Long lotId;
    private Long accountId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private Long buyFillId;
    private LocalDate buyDate;
    private BigDecimal originalQuantity;
    private BigDecimal remainingQuantity;
    private BigDecimal unitCost;
    private String lotStatus;
    private LocalDateTime updateTime;
}
