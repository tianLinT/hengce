package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_account")
public class QuantPaperAccountEntity {
    @TableId(type = IdType.AUTO) private Long accountId;
    private Long employeeId;
    private String accountName;
    private Long strategyVersionId;
    private String strategyVersionName;
    private String strategyConfigJson;
    private String securityType;
    private Integer candidateLimit;
    private BigDecimal initialCash;
    private BigDecimal availableCash;
    private BigDecimal frozenCash;
    private BigDecimal totalEquity;
    private BigDecimal maxTotalPositionPct;
    private BigDecimal maxSinglePositionPct;
    private BigDecimal riskBudgetPct;
    private Integer maxPositions;
    private BigDecimal commissionRate;
    private BigDecimal minimumCommission;
    private BigDecimal stampDutyRate;
    private BigDecimal transferFeeRate;
    private BigDecimal slippageRate;
    private String accountStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
