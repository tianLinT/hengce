package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_monitor_policy")
public class QuantMonitorPolicyEntity {
    @TableId(type = IdType.AUTO) private Long policyId;
    private Long employeeId;
    private Integer maxStaleTradingDays;
    private BigDecimal minCompleteRatioPct;
    private Integer taskFailureThreshold;
    private BigDecimal maxDailyLossPct;
    private BigDecimal maxDrawdownPct;
    private Integer maxConsecutiveLosses;
    private Boolean enabledFlag;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
