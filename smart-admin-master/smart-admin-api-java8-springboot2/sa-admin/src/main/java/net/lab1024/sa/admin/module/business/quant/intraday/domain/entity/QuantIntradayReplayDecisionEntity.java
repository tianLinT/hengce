package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 回放中逐次产生的信号、模拟委托和成交时点。 */
@Data
@TableName("t_quant_intraday_replay_decision")
public class QuantIntradayReplayDecisionEntity {
    @TableId(type = IdType.AUTO)
    private Long replayDecisionId;
    private Long runId;
    private String traceId;
    private Long securityId;
    private LocalDateTime signalTime;
    private LocalDateTime orderTime;
    private LocalDateTime fillTime;
    private LocalDateTime signalBarEnd;
    private LocalDateTime fillBarStart;
    private String action;
    private String tradability;
    private Boolean executableFlag;
    private BigDecimal signalPrice;
    private BigDecimal fillPrice;
    private String reason;
    @TableField(exist = false)
    private String secondaryConfirmationStatus;
    @TableField(exist = false)
    private Integer secondaryConfirmationBars;
    @TableField(exist = false)
    private String secondaryConfirmationNote;
    private LocalDateTime createTime;
}
