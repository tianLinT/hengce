package net.lab1024.sa.admin.module.business.quant.intraday.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 盘中信号人工采纳记录展示对象。 */
@Data
public class QuantIntradaySignalAdoptionVO {
    private Long adoptionId;
    private Long employeeId;
    private Long decisionId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String traceId;
    private String action;
    private String actionLabel;
    private String adoptionStatus;
    private String adoptionStatusLabel;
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
