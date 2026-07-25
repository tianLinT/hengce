package net.lab1024.sa.admin.module.business.quant.signal.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_signal")
/**
 * 策略执行产生的量化信号实体。
 *
 * <p>信号用于研究记录和人工决策，不代表系统已向券商发送交易委托。</p>
 */
public class QuantSignalEntity {
    /** 信号主键。 */
    @TableId(type = IdType.AUTO)
    private Long signalId;
    /** 产生信号的策略主键。 */
    private Long strategyId;
    /** 信号对应的证券主键。 */
    private Long securityId;
    /** 信号所属交易日。 */
    private LocalDate tradeDate;
    /** 信号阶段，例如观察、确认或退出。 */
    private String signalStage;
    /** 信号类型，例如BUY、SELL、HOLD。 */
    private String signalType;
    /** 触发信号时使用的参考价格。 */
    private BigDecimal triggerPrice;
    /** 触发时的26日均线值。 */
    private BigDecimal ma26;
    /** 触发时的60日均线值。 */
    private BigDecimal ma60;
    /** 面向用户的信号原因说明。 */
    private String signalMessage;
    /** 行情数据源时间戳。 */
    private Long sourceTimestamp;
    /** 信号创建时间。 */
    private LocalDateTime createTime;
}
