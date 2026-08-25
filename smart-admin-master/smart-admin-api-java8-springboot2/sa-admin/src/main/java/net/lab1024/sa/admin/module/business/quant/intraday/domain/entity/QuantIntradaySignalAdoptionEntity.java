package net.lab1024.sa.admin.module.business.quant.intraday.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 人工对盘中决策的采纳记录，用于后续评估信号可执行性和人工跟随效果。 */
@Data
@TableName("t_quant_intraday_signal_adoption")
public class QuantIntradaySignalAdoptionEntity {
    @TableId(type = IdType.AUTO)
    private Long adoptionId;
    private Long employeeId;
    private Long decisionId;
    private Long securityId;
    private String traceId;
    private String action;
    private String adoptionStatus;
    private String executionSide;
    private BigDecimal executionPrice;
    private BigDecimal executionQuantity;
    private BigDecimal executionAmount;
    private LocalDateTime executionTime;
    private BigDecimal followPrice;
    private BigDecimal followReturnPct;
    private LocalDateTime followCheckedTime;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
