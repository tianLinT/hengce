package net.lab1024.sa.admin.module.business.quant.market.client;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 标的清单与历史日K统一数据源门面。
 *
 * <p>AKShare优先，异常或空数据时回退TickFlow。实时行情仍由原TickFlow链路负责，
 * 本门面只服务标的中心清单及日K同步。</p>
 */
@Slf4j
@Service
public class QuantSecurityDataClient {

    @Resource
    private AkshareSecurityDataClient akshareClient;

    @Resource
    private TickFlowClient tickFlowClient;

    @Resource
    private TickFlowConfig tickFlowConfig;

    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    @Resource
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;

    /** 查询可转债主数据；可转债暂属增强主数据，失败不影响A股/ETF基础同步。 */
    public List<TickFlowInstrumentDTO> getConvertibleBonds() {
        if (!akshareClient.isConfigured()) {
            return Collections.emptyList();
        }
        try {
            return akshareClient.getConvertibleBonds();
        } catch (RuntimeException exception) {
            log.warn("AKShare可转债主数据暂不可用，本次跳过可转债同步：{}", exception.getMessage());
            dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare可转债主数据不可用，本次只同步A股/ETF/指数：" + exception.getMessage());
            return Collections.emptyList();
        }
    }

    /** 查询主要指数主数据；指数行情走指数专用链路，失败不影响证券基础同步。 */
    public List<TickFlowInstrumentDTO> getIndexInstruments() {
        if (!akshareClient.isConfigured()) {
            return Collections.emptyList();
        }
        try {
            return akshareClient.getIndexInstruments();
        } catch (RuntimeException exception) {
            log.warn("AKShare指数主数据暂不可用，本次跳过指数同步：{}", exception.getMessage());
            dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare指数主数据不可用，本次只同步A股/ETF/可转债：" + exception.getMessage());
            return Collections.emptyList();
        }
    }
    /** 查询全部A股和ETF标的资料。 */
    public List<TickFlowInstrumentDTO> getAllInstruments() {
        if (akshareClient.isConfigured()) {
            try {
                List<TickFlowInstrumentDTO> result = akshareClient.getAllInstruments();
                if (CollectionUtils.isNotEmpty(result)) return result;
                log.warn("AKShare标的清单为空，切换TickFlow");
                dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare标的清单为空，已切换TickFlow");
            } catch (RuntimeException exception) {
                log.warn("AKShare标的清单不可用，切换TickFlow：{}", exception.getMessage());
                dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare标的清单不可用，已切换TickFlow：" + exception.getMessage());
            }
        }
        return getTickFlowInstruments();
    }

    /** 查询单个标的日K，并返回本次实际数据源。 */
    public QuantKlineDataResultDTO getDailyKlines(String symbol, String securityType,
                                                   int count, String adjustType) {
        return getDailyKlines(symbol, securityType, count, adjustType, false);
    }

    /** 查询单个标的日K；forceRefresh用于人工同步时绕过AKShare缓存。 */
    public QuantKlineDataResultDTO getDailyKlines(String symbol, String securityType,
                                                   int count, String adjustType, boolean forceRefresh) {
        String akshareFailure = null;
        if (akshareClient.isConfigured()) {
            try {
                QuantKlineDataResultDTO result = akshareClient.getDailyKlines(
                        symbol, securityType, count, adjustType, forceRefresh);
                if (result != null && CollectionUtils.isNotEmpty(result.getItems())) return result;
                log.warn("AKShare日K为空，切换TickFlow：{}", symbol);
                dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare日K为空，已切换TickFlow：" + symbol);
            } catch (RuntimeException exception) {
                akshareFailure = exception.getMessage();
                log.warn("AKShare日K不可用，切换TickFlow：{} {}", symbol, exception.getMessage());
                dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare日K不可用，已切换TickFlow：" + symbol + " " + exception.getMessage());
            }
        }
        // TickFlow does not cover standalone concept boards. When AKShare is unavailable,
        // use Eastmoney's board-history endpoint instead of treating concept data as empty.
        if ("CONCEPT".equalsIgnoreCase(securityType)) {
            String conceptCode = StringUtils.substringAfter(symbol, ".");
            if (StringUtils.isNotBlank(conceptCode)) {
                try {
                    List<TickFlowKlineDTO> conceptItems = eastmoneyAnalysisClient.getSectorKlines(conceptCode, count);
                    if (CollectionUtils.isNotEmpty(conceptItems)) {
                        dataSourceHealthService.recordFallback("EASTMONEY_CONCEPT", "概念日K已从东方财富板块历史接口恢复：" + symbol);
                        return new QuantKlineDataResultDTO(conceptItems, "EASTMONEY_CONCEPT");
                    }
                } catch (RuntimeException exception) {
                    log.warn("概念板块东方财富日K也不可用：{} {}", symbol, exception.getMessage());
                }
            }
        }
        try {
            List<TickFlowKlineDTO> items = tickFlowClient.getDailyKlines(symbol, count, adjustType);
            return new QuantKlineDataResultDTO(items, "TickFlow");
        } catch (RuntimeException tickFlowFailure) {
            if (StringUtils.isBlank(akshareFailure)) throw tickFlowFailure;
            throw new BusinessException("AKShare首选源失败："
                    + StringUtils.abbreviate(akshareFailure, 420)
                    + "；TickFlow回退源失败："
                    + StringUtils.abbreviate(StringUtils.defaultString(tickFlowFailure.getMessage(),
                    tickFlowFailure.getClass().getSimpleName()), 420));
        }
    }

    /** 根据本次实际来源返回批量任务的最小请求间隔。 */
    public long recommendedIntervalMillis(String dataSource) {
        if (dataSource != null && dataSource.startsWith("AKShare")) {
            return 100L;
        }
        if (dataSource == null && akshareClient.isConfigured()) {
            return 500L;
        }
        return Math.max(1000L, 60_000L /
                Math.max(1, tickFlowConfig.getRealtime().getMaxRequestsPerMinute()) + 200L);
    }

    private List<TickFlowInstrumentDTO> getTickFlowInstruments() {
        List<String> symbols = new ArrayList<>();
        symbols.addAll(tickFlowClient.getUniverseSymbols("CN_Equity_A"));
        symbols.addAll(tickFlowClient.getUniverseSymbols("CN_ETF"));
        if (symbols.isEmpty()) return Collections.emptyList();
        List<TickFlowInstrumentDTO> result = new ArrayList<>();
        for (int from = 0; from < symbols.size(); from += 1000) {
            result.addAll(tickFlowClient.getInstruments(
                    symbols.subList(from, Math.min(from + 1000, symbols.size()))));
        }
        return result;
    }
}
