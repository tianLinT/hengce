package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_paper_plan")
public class QuantPaperPlanEntity {
    @TableId(type = IdType.AUTO) private Long planId;
    private Long accountId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private LocalDate signalDate;
    private String side;
    private Integer score;
    private String reasonJson;
    private BigDecimal targetPositionPct;
    private BigDecimal stopLoss;
    private BigDecimal takeProfit;
    private Long strategyVersionId;
    private String strategyVersionName;
    private String strategyConfigJson;
    private LocalDate dataCutoffDate;
    private String planStatus;
    private String statusNote;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
