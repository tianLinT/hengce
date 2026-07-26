package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class ZhituStockDataVO {
    private boolean enabled;
    private boolean configured;
    private boolean hasData;
    private String provider = "智兔数服";
    private Long securityId;
    private String symbol;
    private String securityName;
    private Integer dailyLimit;
    private Integer usedToday;
    private Integer remainingToday;
    private ZhituRealtimeQuoteVO realtimeQuote;
    private ZhituIntradayDailyKVO intradayDailyK;
    private ZhituCompanyProfileVO companyProfile;
    private List<ZhituFinancialMetricVO> financialMetrics = new ArrayList<>();
    private List<ZhituLimitPriceVO> recentLimitPrices = new ArrayList<>();
    private Integer limitPriceCount;
    private LocalDateTime quoteFetchedAt;
    private LocalDateTime intradayDailyKFetchedAt;
    private LocalDateTime profileFetchedAt;
    private LocalDateTime financialFetchedAt;
    private LocalDateTime limitPriceFetchedAt;
    private List<String> warnings = new ArrayList<>();
}
