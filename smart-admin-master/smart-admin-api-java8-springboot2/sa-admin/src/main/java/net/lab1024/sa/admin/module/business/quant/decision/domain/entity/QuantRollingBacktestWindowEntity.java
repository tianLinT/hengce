package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 滚动样本外验证窗口实体，保存单个训练窗口及其后续验证区间的绩效。
 */
@Data
@TableName("t_quant_rolling_backtest_window")
public class QuantRollingBacktestWindowEntity {
    /**
     * 滚动验证窗口主键。
     */
    @TableId(type = IdType.AUTO)
    private Long windowId;
    /**
     * 所属回测运行主键或当前运行主键。
     */
    private Long runId;
    /**
     * 窗口在本次运行中的顺序号。
     */
    private Integer sequenceNo;
    /**
     * 训练区间开始日期。
     */
    private LocalDate trainingStartDate;
    /**
     * 训练区间结束日期。
     */
    private LocalDate trainingEndDate;
    /**
     * 样本外验证区间开始日期。
     */
    private LocalDate validationStartDate;
    /**
     * 样本外验证区间结束日期。
     */
    private LocalDate validationEndDate;
    /**
     * 训练区间策略收益率。
     */
    private BigDecimal trainingReturnPct;
    /**
     * 样本外验证区间策略收益率。
     */
    private BigDecimal validationReturnPct;
    /**
     * 同期基准收益率，单位为百分比。
     */
    private BigDecimal benchmarkReturnPct;
    /**
     * 策略收益率减去基准收益率后的超额收益。
     */
    private BigDecimal excessReturnPct;
    /**
     * 回测期间最大回撤，单位为百分比。
     */
    private BigDecimal maxDrawdownPct;
    /**
     * 按回测收益序列计算的夏普比率。
     */
    private BigDecimal sharpeRatio;
    /**
     * 成功完成的交易或成交笔数。
     */
    private Integer tradeCount;
    /**
     * 验证窗口对应的市场环境代码。
     */
    private String marketRegime;
    /**
     * 市场环境的显示名称。
     */
    private String marketRegimeLabel;
    /**
     * 该验证窗口是否达到验收标准。
     */
    private Boolean qualified;
    /**
     * 窗口验收规则及结果JSON。
     */
    private String qualificationNotesJson;
}
