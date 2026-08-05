package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

/** 一次持仓提醒扫描的汇总结果。 */
@Data
public class QuantNotificationScanSummaryVO {
    private boolean executed;
    private String marketStatus;
    private int employeeCount;
    private int positionCount;
    private int actionableCount;
    private int sentCount;
    private int deduplicatedCount;
    /** 因用户选择“今天不再提醒”而跳过的持仓数量。 */
    private int silencedCount;
    private int failedCount;
    private int retrySentCount;
    private String message;
}
