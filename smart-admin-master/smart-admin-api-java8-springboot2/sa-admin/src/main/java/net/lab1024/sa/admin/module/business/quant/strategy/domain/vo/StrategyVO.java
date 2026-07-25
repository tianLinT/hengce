package net.lab1024.sa.admin.module.business.quant.strategy.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class StrategyVO {
    private Long strategyId;
    private String strategyName;
    private String strategyCode;
    private String strategyType;
    private String ruleJson;
    private Integer shortPeriod;
    private Integer longPeriod;
    private String belowShortAction;
    private String belowLongAction;
    private String aboveBothAction;
    private Long groupId;
    private String groupName;
    private Boolean enabledFlag;
    private Integer version;
    private String remark;
    private LocalDateTime updateTime;
    private LocalDateTime createTime;
}
