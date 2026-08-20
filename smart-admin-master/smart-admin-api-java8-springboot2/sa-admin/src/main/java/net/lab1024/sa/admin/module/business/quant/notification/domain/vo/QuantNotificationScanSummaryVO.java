package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

/** 一次持仓提醒扫描的汇总结果。 */
@Data
public class QuantNotificationScanSummaryVO {
    private boolean executed;
    private String marketStatus;
    private int employeeCount;
    private int positionCount;
    /** 本轮扫描的未持仓自选标的数量。 */
    private int watchlistCount;
    /** 自选标的中形成有效观察提醒的数量。 */
    private int watchlistActionableCount;
    private int actionableCount;
    private int sentCount;
    private int deduplicatedCount;
    /** 因用户选择“今天不再提醒”而跳过的持仓数量。 */
    private int silencedCount;
    /** 因用户关闭某类提醒而跳过的持仓信号数量。 */
    private int preferenceSkippedCount;
    private int failedCount;
    private int retrySentCount;
    private String message;
}
