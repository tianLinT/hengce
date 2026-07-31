package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 分钟K按时间顺序回放的运行记录。 */
@Data
@TableName("t_quant_intraday_replay_run")
public class QuantIntradayReplayRunEntity {
    @TableId(type = IdType.AUTO)
    private Long runId;
    private Long employeeId;
    private Long securityId;
    private Long configId;
    private String traceId;
    private Long priceBasisSnapshotId;
    private LocalDate tradeDate;
    private String runStatus;
    private Integer barCount;
    private Integer buySignalCount;
    private Integer reduceSignalCount;
    private Integer exitSignalCount;
    private LocalDateTime firstBuyTime;
    private BigDecimal firstBuyPrice;
    private BigDecimal closePrice;
    private BigDecimal closeReturnPct;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}

