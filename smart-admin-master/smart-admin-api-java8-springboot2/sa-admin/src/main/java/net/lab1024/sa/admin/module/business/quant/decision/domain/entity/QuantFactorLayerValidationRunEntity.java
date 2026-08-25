package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 因子分层收益验证批次记录，用于长期追踪不同策略参数的稳定性。 */
@Data
@TableName("t_quant_factor_layer_validation_run")
public class QuantFactorLayerValidationRunEntity {
    @TableId(type = IdType.AUTO)
    private Long runId;
    private Long employeeId;
    private Long strategyVersionId;
    private String strategyVersionName;
    private String securityType;
    private String adjustType;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer sampleLimit;
    private Integer sampleSecurityCount;
    private Integer holdingDays;
    private Integer layerCount;
    private Integer totalObservationCount;
    private String conclusion;
    private BigDecimal totalSpreadPct;
    private BigDecimal totalTopReturnPct;
    private BigDecimal totalBottomReturnPct;
    private String requestJson;
    private String resultJson;
    private LocalDateTime createTime;
}