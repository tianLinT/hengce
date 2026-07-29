package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 模拟交易账户实体，保存账户资金、策略快照、交易成本和风险约束。
 */
@Data
@TableName("t_quant_paper_account")
public class QuantPaperAccountEntity {
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    @TableId(type = IdType.AUTO)
    private Long accountId;
    /**
     * 账户所属用户ID。
     */
    private Long employeeId;
    /**
     * 模拟账户名称。
     */
    private String accountName;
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
     * 允许交易的证券类型，例如ALL、STOCK或ETF。
     */
    private String securityType;
    /**
     * 每次选股进入计划的最大候选数量。
     */
    private Integer candidateLimit;
    /**
     * 账户初始资金。
     */
    private BigDecimal initialCash;
    /**
     * 当前可用现金。
     */
    private BigDecimal availableCash;
    /**
     * 已被委托冻结的现金。
     */
    private BigDecimal frozenCash;
    /**
     * 账户总权益，等于现金与持仓市值之和。
     */
    private BigDecimal totalEquity;
    /**
     * 账户总仓位上限，单位为百分比。
     */
    private BigDecimal maxTotalPositionPct;
    /**
     * 单只证券仓位上限，单位为百分比。
     */
    private BigDecimal maxSinglePositionPct;
    /**
     * 单笔交易最大风险预算占总权益的比例。
     */
    private BigDecimal riskBudgetPct;
    /**
     * 账户允许同时持有的最大证券数量。
     */
    private Integer maxPositions;
    /**
     * 佣金费率。
     */
    private BigDecimal commissionRate;
    /**
     * 单笔最低佣金金额。
     */
    private BigDecimal minimumCommission;
    /**
     * 股票卖出印花税率。
     */
    private BigDecimal stampDutyRate;
    /**
     * 过户费率。
     */
    private BigDecimal transferFeeRate;
    /**
     * 模拟成交滑点率。
     */
    private BigDecimal slippageRate;
    /**
     * 账户状态，例如ACTIVE或PAUSED。
     */
    private String accountStatus;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
