package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_live_trade")
public class QuantLiveTradeEntity {
    @TableId(type = IdType.AUTO)
    private Long liveTradeId;
    private Long validationAccountId;
    private Long employeeId;
    private Long paperFillId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String externalTradeId;
    private LocalDateTime tradeTime;
    private String side;
    private BigDecimal quantity;
    private BigDecimal price;
    private BigDecimal amount;
    private BigDecimal commission;
    private BigDecimal stampDuty;
    private BigDecimal transferFee;
    private BigDecimal otherFee;
    private BigDecimal totalFee;
    private String sourceType;
    private String importBatchNo;
    private String tradeStatus;
    private String remark;
    private String voidReason;
    private LocalDateTime voidTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
