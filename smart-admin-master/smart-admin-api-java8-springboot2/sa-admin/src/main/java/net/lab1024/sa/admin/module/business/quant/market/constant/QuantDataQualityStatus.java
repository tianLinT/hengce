package net.lab1024.sa.admin.module.business.quant.market.constant;

/** 日K数据质量状态。 */
public final class QuantDataQualityStatus {

    public static final String COMPLETE = "COMPLETE";
    public static final String INSUFFICIENT_HISTORY = "INSUFFICIENT_HISTORY";
    public static final String MISSING_LATEST = "MISSING_LATEST";
    public static final String MIDDLE_GAP = "MIDDLE_GAP";
    public static final String PRICE_ANOMALY = "PRICE_ANOMALY";
    public static final String SYNC_FAILED = "SYNC_FAILED";

    private QuantDataQualityStatus() {
    }
}
