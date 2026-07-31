package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 单个标的盘中行情快照。
 *
 * <p>同时返回现价、当天动态日K和指定周期分钟K，减少页面重复请求。</p>
 */
@Data
public class RealtimeMarketSnapshotVO {

    /** 数据服务名称。 */
    private String provider;
    /** AKShare底层公开行情来源。 */
    private String source;
    /** 本地标的主键。 */
    private Long securityId;
    /** 标准证券代码，例如600519.SH。 */
    private String symbol;
    /** 证券名称。 */
    private String securityName;
    /** STOCK或ETF。 */
    private String securityType;
    /** 分钟周期：1、5、15、30或60。 */
    private String period;
    /** PRE_OPEN、集合竞价、开盘等待、TRADING_AM、LUNCH_BREAK、TRADING_PM、CLOSED或NO_DATA。 */
    private String marketStatus;
    /** 本次页面请求的数据日期。 */
    private LocalDate dataDate;
    /** Python服务完成抓取和转换的时间。 */
    private LocalDateTime fetchedAt;
    /** 是否正在使用延迟或旧缓存数据。 */
    private boolean stale;
    /** 当前行情报价。 */
    private RealtimeQuoteVO quote;
    /** 当天动态日K。 */
    private IntradayDailyKVO intradayDailyK;
    /** 当天指定周期分钟K。 */
    private List<MinuteKlineVO> minuteBars = new ArrayList<>();
    /** 数据缺失、延迟或降级提示。 */
    private List<String> warnings = new ArrayList<>();
}
