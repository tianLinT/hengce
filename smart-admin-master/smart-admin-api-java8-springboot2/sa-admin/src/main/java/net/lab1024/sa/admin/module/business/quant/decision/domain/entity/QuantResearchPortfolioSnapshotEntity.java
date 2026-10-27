package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Research-only daily holdings selected by the frozen validation champion. */
@Data
@TableName("t_quant_research_portfolio_snapshot")
public class QuantResearchPortfolioSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private Long employeeId;
    private Long baselineValidationRunId;
    private String protocolVersion;
    private String candidateCode;
    private LocalDate scoreDate;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String industryName;
    private Integer rankNo;
    private Integer candidateScore;
    private BigDecimal referenceClose;
    private LocalDate forward5TradeDate;
    private BigDecimal forward5ReturnPct;
    private BigDecimal forward5RelativePct;
    private LocalDate forward10TradeDate;
    private BigDecimal forward10ReturnPct;
    private BigDecimal forward10RelativePct;
    private LocalDate forward20TradeDate;
    private BigDecimal forward20ReturnPct;
    private BigDecimal forward20RelativePct;
    private String outcomeStatus;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
