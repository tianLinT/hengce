package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 量化统一监控策略实体，配置数据质量、任务失败和账户风险阈值。
 */
@Data
@TableName("t_quant_monitor_policy")
public class QuantMonitorPolicyEntity {
    /**
     * 监控策略主键。
     */
    @TableId(type = IdType.AUTO)
    private Long policyId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 行情数据允许滞后的最大交易日数。
     */
    private Integer maxStaleTradingDays;
    /**
     * 数据完整率最低阈值，单位为百分比。
     */
    private BigDecimal minCompleteRatioPct;
    /**
     * 连续任务失败达到告警或暂停的次数阈值。
     */
    private Integer taskFailureThreshold;
    /**
     * 单日新增买入金额上限，单位为账户权益百分比。
     */
    private BigDecimal maxDailyBuyAmountPct;
    /**
     * 账户单日亏损上限，单位为百分比。
     */
    private BigDecimal maxDailyLossPct;
    /**
     * 账户最大回撤上限，单位为百分比。
     */
    private BigDecimal maxDrawdownPct;
    /**
     * 允许的最大连续亏损交易次数。
     */
    private Integer maxConsecutiveLosses;
    /**
     * 监控策略是否启用。
     */
    private Boolean enabledFlag;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
