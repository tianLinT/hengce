package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSONObject;

import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareIndexClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareMarketDataClient;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 代表性数据源探针。
 *
 * <p>用少量固定标的验证关键链路，不做全市场扫描：股票、ETF、指数和可转债日K。</p>
 */
@Service
public class QuantDataSourceRepresentativeProbeService {

    private static final String STOCK_PROBE = "AKSHARE_PROBE_STOCK";
    private static final String ETF_PROBE = "AKSHARE_PROBE_ETF";
    private static final String INDEX_PROBE = "AKSHARE_PROBE_INDEX";
    private static final String CBOND_PROBE = "AKSHARE_PROBE_CBOND";
    private static final int OVERVIEW_COOLDOWN_SECONDS = 300;

    @Resource
    private AkshareMarketDataClient marketDataClient;
    @Resource
    private AkshareSecurityDataClient securityDataClient;
    @Resource
    private AkshareIndexClient indexClient;
    @Resource
    private AkshareMarketDataConfig marketConfig;
    @Resource
    private QuantDataSourceHealthService healthService;

    private LocalDateTime lastProbeTime;

    /**
     * 交易时段内每 10 分钟探测一次，减少对 AKShare 上游压力。
     */
    @Scheduled(cron = "${quant.data-source-probe.cron:0 0/10 9-15 * * MON-FRI}")
    public void scheduledProbe() {
        probe(true);
    }

    /**
     * 监控页打开时补一次冷却探测，避免刚启动后一直显示“尚未产生快照”。
     */
    public synchronized void probe(boolean force) {
        LocalDateTime now = LocalDateTime.now();
        if (!force && lastProbeTime != null
                && Duration.between(lastProbeTime, now).getSeconds() < OVERVIEW_COOLDOWN_SECONDS) {
            return;
        }
        lastProbeTime = now;
        if (!marketConfig.isEnabled() || StringUtils.isBlank(marketConfig.getBaseUrl())) {
            recordDisabled(STOCK_PROBE, "股票分时探针");
            recordDisabled(ETF_PROBE, "ETF分时探针");
            recordDisabled(INDEX_PROBE, "指数行情探针");
            recordDisabled(CBOND_PROBE, "可转债覆盖探针");
            return;
        }
        probeRealtime(STOCK_PROBE, "股票分时探针", "000001.SZ", "STOCK");
        probeRealtime(ETF_PROBE, "ETF分时探针", "510300.SH", "ETF");
        probeIndex();
        probeConvertibleBond();
    }

    private void probeRealtime(String sourceCode, String sourceName, String symbol, String type) {
        long start = System.currentTimeMillis();
        try {
            marketDataClient.getSnapshot(symbol, type, "1", false);
            healthService.recordSuccess(sourceCode, sourceName, baseUrl(), "PROBE_REALTIME",
                    System.currentTimeMillis() - start, sourceName + "正常：" + symbol);
        } catch (RuntimeException exception) {
            healthService.recordFailure(sourceCode, sourceName, baseUrl(), "PROBE_REALTIME",
                    System.currentTimeMillis() - start, exception.getMessage());
        }
    }

    private void probeIndex() {
        long start = System.currentTimeMillis();
        try {
            List<IndexQuoteVO> quotes = indexClient.getMajorIndexQuotes();
            IndexTrendVO intraday = indexClient.getIndexTrend("000300.SH", "intraday", 240);
            QuantKlineDataResultDTO daily = securityDataClient.getDailyKlines(
                    "000300.SH", "INDEX", 5, "none");
            JSONObject snapshot = marketDataClient.getSnapshot(
                    "000300.SH", "INDEX", "5", false);
            boolean quotesMissing = quotes == null || quotes.isEmpty();
            boolean intradayMissing = intraday == null || intraday.getPoints() == null
                    || intraday.getPoints().isEmpty();
            boolean dailyMissing = daily == null || daily.getItems() == null
                    || daily.getItems().isEmpty();
            boolean snapshotMissing = snapshot == null
                    || snapshot.getJSONArray("minuteBars") == null
                    || snapshot.getJSONArray("minuteBars").isEmpty();
            if (quotesMissing || intradayMissing || dailyMissing || snapshotMissing) {
                healthService.recordFailure(INDEX_PROBE, "指数行情探针", baseUrl(), "PROBE_INDEX",
                        System.currentTimeMillis() - start,
                        "指数实时/分时/日K组合探针存在空数据");
                return;
            }
            healthService.recordSuccess(INDEX_PROBE, "指数行情探针", baseUrl(), "PROBE_INDEX",
                    System.currentTimeMillis() - start,
                    "指数实时/分时/日K组合探针正常：沪深300");
        } catch (RuntimeException exception) {
            healthService.recordFailure(INDEX_PROBE, "指数行情探针", baseUrl(), "PROBE_INDEX",
                    System.currentTimeMillis() - start, exception.getMessage());
        }
    }

    private void probeConvertibleBond() {
        long start = System.currentTimeMillis();
        try {
            QuantKlineDataResultDTO daily = securityDataClient.getDailyKlines(
                    "127114.SZ", "CONVERTIBLE_BOND", 1, "none");
            if (daily == null || daily.getItems() == null || daily.getItems().isEmpty()) {
                healthService.recordFailure(CBOND_PROBE, "可转债行情探针", baseUrl(), "PROBE_CBOND",
                        System.currentTimeMillis() - start, "可转债日K返回空数据");
                return;
            }
            JSONObject snapshot = marketDataClient.getSnapshot(
                    "127114.SZ", "CONVERTIBLE_BOND", "1", false);
            if (snapshot == null || snapshot.getJSONArray("minuteBars") == null
                    || snapshot.getJSONArray("minuteBars").isEmpty()) {
                healthService.recordFailure(CBOND_PROBE, "可转债行情探针", baseUrl(), "PROBE_CBOND",
                        System.currentTimeMillis() - start, "可转债分钟K返回空数据");
                return;
            }
            healthService.recordSuccess(CBOND_PROBE, "可转债行情探针", baseUrl(), "PROBE_CBOND",
                    System.currentTimeMillis() - start, "可转债日K/分钟K探针正常：127114.SZ");
        } catch (RuntimeException exception) {
            healthService.recordFailure(CBOND_PROBE, "可转债行情探针", baseUrl(), "PROBE_CBOND",
                    System.currentTimeMillis() - start, exception.getMessage());
        }
    }

    private void recordDisabled(String sourceCode, String sourceName) {
        healthService.recordDisabled(sourceCode, sourceName, baseUrl(), "AKShare未启用或服务地址未配置");
    }

    private String baseUrl() {
        return StringUtils.removeEnd(StringUtils.trimToEmpty(marketConfig.getBaseUrl()), "/");
    }
}
