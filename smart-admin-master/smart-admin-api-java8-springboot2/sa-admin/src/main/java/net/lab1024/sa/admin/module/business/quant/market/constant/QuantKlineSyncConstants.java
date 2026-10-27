package net.lab1024.sa.admin.module.business.quant.market.constant;

/** 日K同步范围的统一定义。 */
public final class QuantKlineSyncConstants {

    public static final int INCREMENTAL_COUNT = 5;
    public static final int FULL_HISTORY_COUNT = 1500;
    /** Smaller upsert statements avoid long InnoDB stalls while retaining batch efficiency. */
    public static final int DATABASE_BATCH_SIZE = 500;
    public static final int DATABASE_MAX_ATTEMPTS = 2;

    private QuantKlineSyncConstants() {
    }
}
