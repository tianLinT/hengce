package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟交易计划实体，由策略信号生成并保存计划执行条件和参数快照。
 */
@Data
@TableName("t_quant_paper_plan")
public class QuantPaperPlanEntity {
    /**
     * 模拟交易计划主键或关联计划ID。
     */
    @TableId(type = IdType.AUTO)
    private Long planId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * 证券标准代码。
     */
    private String symbol;
    /**
     * 证券名称。
     */
    private String securityName;
    /**
     * 产生策略信号的交易日期。
     */
    private LocalDate signalDate;
    /**
     * 交易方向，例如BUY或SELL。
     */
    private String side;
    /**
     * 产生计划时的综合评分。
     */
    private Integer score;
    /**
     * 产生交易计划的理由JSON。
     */
    private String reasonJson;
    /**
     * 计划执行后的目标仓位比例。
     */
    private BigDecimal targetPositionPct;
    /**
     * 计划止损价格。
     */
    private BigDecimal stopLoss;
    /**
     * 计划止盈价格。
     */
    private BigDecimal takeProfit;
    /**
     * 关联的策略版本ID。
     */
    private Long strategyVersionId;
    /**
     * 策略版本名称快照。
     */
    private String strategyVersionName;
    /**
     * 策略参数的不可变JSON快照。
     */
    private String strategyConfigJson;
    /**
     * 生成信号时允许使用的数据截止日期。
     */
    private LocalDate dataCutoffDate;
    /**
     * 计划状态。
     */
    private String planStatus;
    /**
     * 计划状态补充说明。
     */
    private String statusNote;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
