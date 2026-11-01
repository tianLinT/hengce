package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustryItemDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustrySnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityEnrichmentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityStatusHistoryBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialDisclosureBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialMetricBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantMarketCapHistoryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 本地AKShare标的清单与历史日K客户端。
 *
 * <p>Python服务负责新浪、腾讯、BaoStock和东方财富公开源之间的选择；本客户端只校验协议并转换为
 * Java后台已有的标的、K线DTO。</p>
 */
@Slf4j
@Service
public class AkshareSecurityDataClient {

    @Resource
    private AkshareMarketDataConfig config;
    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    private RestTemplate restTemplate;
    private RestTemplate directoryRestTemplate;
    private RestTemplate industryRestTemplate;

    @PostConstruct
    public void init() {
        restTemplate = createRestTemplate(config.getConnectTimeoutMillis(), config.getReadTimeoutMillis());
        directoryRestTemplate = createRestTemplate(
                config.getConnectTimeoutMillis(), config.getDirectoryReadTimeoutMillis());
        industryRestTemplate = createRestTemplate(
                config.getConnectTimeoutMillis(), config.getIndustryReadTimeoutMillis());
    }

    static RestTemplate createRestTemplate(int connectTimeoutMillis, int readTimeoutMillis) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, connectTimeoutMillis));
        factory.setReadTimeout(Math.max(20000, readTimeoutMillis));
        return new RestTemplate(factory);
    }

    /** 一次读取全部A股和ETF主数据。 */
    public List<TickFlowInstrumentDTO> getAllInstruments() {
        JSONObject root = exchange("/api/security/universe", null, null, null, null, directoryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        if (items == null) {
            return Collections.emptyList();
        }
        List<TickFlowInstrumentDTO> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            result.add(parseInstrument(items.getJSONObject(i)));
        }
        return result;
    }

    static TickFlowInstrumentDTO parseInstrument(JSONObject item) {
        TickFlowInstrumentDTO dto = new TickFlowInstrumentDTO();
        if (item == null) return dto;
        dto.setSymbol(item.getString("symbol"));
        dto.setCode(item.getString("code"));
        dto.setName(item.getString("name"));
        dto.setType(item.getString("type"));
        dto.setExchange(item.getString("exchange"));
        dto.setRegion(item.getString("region"));
        if (StringUtils.isNotBlank(item.getString("listingDate"))) {
            dto.setListingDate(LocalDate.parse(item.getString("listingDate")));
        }
        if (StringUtils.isNotBlank(item.getString("delistingDate"))) {
            dto.setDelistingDate(LocalDate.parse(item.getString("delistingDate")));
        }
        dto.setDelistingStatus(item.getString("delistingStatus"));
        dto.setListedFlag(item.getBoolean("listedFlag"));
        dto.setIndustryCode(item.getString("industryCode"));
        dto.setIndustryName(item.getString("industryName"));
        dto.setIndustrySource(item.getString("industrySource"));
        dto.setIndustryClassification(item.getString("classification"));
        return dto;
    }


    /** 读取可转债主数据清单。 */
    public List<TickFlowInstrumentDTO> getConvertibleBonds() {
        JSONObject root = exchange(
                "/api/security/convertible-bonds", null, null, null, false, directoryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        if (items == null) {
            return Collections.emptyList();
        }
        List<TickFlowInstrumentDTO> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            TickFlowInstrumentDTO dto = new TickFlowInstrumentDTO();
            dto.setSymbol(item.getString("symbol"));
            dto.setCode(item.getString("code"));
            dto.setName(item.getString("name"));
            dto.setType(StringUtils.defaultIfBlank(item.getString("type"), "CONVERTIBLE_BOND"));
            dto.setExchange(item.getString("exchange"));
            dto.setRegion(StringUtils.defaultIfBlank(item.getString("region"), "CN"));
            dto.setUnderlyingCode(item.getString("underlyingCode"));
            dto.setUnderlyingName(item.getString("underlyingName"));
            dto.setConversionPrice(item.getBigDecimal("conversionPrice"));
            if (StringUtils.isNotBlank(item.getString("maturityDate"))) {
                dto.setMaturityDate(LocalDate.parse(item.getString("maturityDate")));
            }
            dto.setRedemptionStatus(item.getString("redemptionStatus"));
            dto.setRedemptionStatusUpdated(Boolean.TRUE.equals(item.getBoolean("redemptionStatusUpdated")));
            if (StringUtils.isNotBlank(item.getString("redemptionStatusUpdateTime"))) {
                dto.setRedemptionStatusUpdateTime(LocalDateTime.parse(item.getString("redemptionStatusUpdateTime").replace(' ', 'T')));
            }
            dto.setMasterDataStatus(item.getString("masterDataStatus"));
            dto.setMasterDataMessage(item.getString("masterDataMessage"));
            if (StringUtils.isNotBlank(item.getString("masterDataUpdateTime"))) {
                dto.setMasterDataUpdateTime(LocalDateTime.parse(item.getString("masterDataUpdateTime").replace(' ', 'T')));
            }
            result.add(dto);
        }
        return result;
    }

    /** 读取主要指数主数据清单。 */
    public List<TickFlowInstrumentDTO> getIndexInstruments() {
        JSONObject root = exchange("/api/security/indexes", null, null, null, false, directoryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        if (items == null) {
            return Collections.emptyList();
        }
        List<TickFlowInstrumentDTO> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            TickFlowInstrumentDTO dto = new TickFlowInstrumentDTO();
            dto.setSymbol(item.getString("symbol"));
            dto.setCode(item.getString("code"));
            dto.setName(item.getString("name"));
            dto.setType(StringUtils.defaultIfBlank(item.getString("type"), "INDEX"));
            dto.setExchange(item.getString("exchange"));
            dto.setRegion(StringUtils.defaultIfBlank(item.getString("region"), "CN"));
            if (StringUtils.isNotBlank(item.getString("listingDate"))) {
                dto.setListingDate(LocalDate.parse(item.getString("listingDate")));
            }
            dto.setMasterDataStatus(item.getString("masterDataStatus"));
            dto.setMasterDataMessage(item.getString("masterDataMessage"));
            if (StringUtils.isNotBlank(item.getString("masterDataUpdateTime"))) {
                dto.setMasterDataUpdateTime(LocalDateTime.parse(item.getString("masterDataUpdateTime").replace(' ', 'T')));
            }
            result.add(dto);
        }
        return result;
    }

    /** 读取独立概念板块目录，供概念成分同步在东方财富不可用时降级使用。 */
    public List<SectorHeatVO> getConceptSectors() {
        JSONObject root = exchange("/api/security/concepts", null, null, null, false, industryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        List<SectorHeatVO> result = new ArrayList<>();
        if (items == null) return result;
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            SectorHeatVO vo = new SectorHeatVO();
            vo.setSectorCode(item.getString("sectorCode"));
            vo.setSectorName(item.getString("sectorName"));
            vo.setSectorType(StringUtils.defaultIfBlank(item.getString("sectorType"), "概念"));
            if (StringUtils.isNotBlank(item.getString("quoteDate"))) vo.setQuoteDate(LocalDate.parse(item.getString("quoteDate")));
            vo.setLatestPoint(item.getBigDecimal("latestPoint"));
            vo.setChangePct(item.getBigDecimal("changePct"));
            vo.setChangeAmount(item.getBigDecimal("changeAmount"));
            vo.setAmount(item.getBigDecimal("amount"));
            vo.setRiseCount(item.getInteger("riseCount"));
            vo.setFallCount(item.getInteger("fallCount"));
            vo.setFlatCount(item.getInteger("flatCount"));
            result.add(vo);
        }
        return result;
    }

    /** 读取一个独立概念的成分股票。 */
    public List<ThemeSecurityVO> getConceptSecurities(String conceptCode, String conceptName, int count) {
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/security/concepts/" + conceptCode + "/constituents")
                .queryParam("name", StringUtils.defaultString(conceptName))
                .queryParam("forceRefresh", false);
        JSONObject root = exchange("/api/security/concepts/" + conceptCode + "/constituents", builder, industryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        List<ThemeSecurityVO> result = new ArrayList<>();
        if (items == null) return result;
        for (int i = 0; i < items.size() && result.size() < Math.max(1, count); i++) {
            JSONObject item = items.getJSONObject(i);
            ThemeSecurityVO vo = new ThemeSecurityVO();
            vo.setCode(item.getString("code"));
            vo.setSymbol(item.getString("symbol"));
            vo.setSecurityName(item.getString("securityName"));
            vo.setMarket(item.getString("market"));
            vo.setSectorNames(item.getString("sectorNames"));
            if (StringUtils.isNotBlank(item.getString("quoteDate"))) vo.setQuoteDate(LocalDate.parse(item.getString("quoteDate")));
            vo.setLastPrice(item.getBigDecimal("lastPrice"));
            vo.setChangePct(item.getBigDecimal("changePct"));
            vo.setAmount(item.getBigDecimal("amount"));
            vo.setTurnoverRate(item.getBigDecimal("turnoverRate"));
            vo.setPeRatio(item.getBigDecimal("peRatio"));
            result.add(vo);
        }
        return result;
    }

    /** 读取独立概念板块日K。 */
    public List<TickFlowKlineDTO> getConceptKlines(String conceptCode, int count) {
        JSONObject root = exchange("/api/security/CONCEPT." + conceptCode + "/daily",
                "CONCEPT", count, "none", false, industryRestTemplate);
        JSONArray items = root.getJSONArray("items");
        List<TickFlowKlineDTO> result = new ArrayList<>();
        if (items == null) return result;
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            TickFlowKlineDTO dto = new TickFlowKlineDTO();
            dto.setTradeDate(LocalDate.parse(item.getString("tradeDate")));
            dto.setOpenPrice(item.getBigDecimal("openPrice"));
            dto.setHighPrice(item.getBigDecimal("highPrice"));
            dto.setLowPrice(item.getBigDecimal("lowPrice"));
            dto.setClosePrice(item.getBigDecimal("closePrice"));
            dto.setPrevClose(item.getBigDecimal("prevClose"));
            dto.setVolume(item.getLong("volume"));
            dto.setAmount(item.getBigDecimal("amount"));
            dto.setTimestamp(item.getLong("timestamp"));
            result.add(dto);
        }
        return result;
    }

    /** 读取BaoStock优先、东方财富和新浪降级的当前行业快照。 */
    public QuantIndustrySnapshotDTO getIndustrySnapshot(boolean forceRefresh) {
        return getIndustrySnapshot(null, forceRefresh);
    }

    /** 指定日期只允许Python服务返回BaoStock历史快照，不允许当前行业降级。 */
    public QuantIndustrySnapshotDTO getIndustrySnapshot(LocalDate industryDate, boolean forceRefresh) {
        JSONObject root = exchange("/api/security/industries", null, null, null, forceRefresh,
                industryRestTemplate, industryDate);
        QuantIndustrySnapshotDTO result = new QuantIndustrySnapshotDTO();
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        result.setClassification(root.getString("classification"));
        if (StringUtils.isNotBlank(root.getString("snapshotDate"))) {
            result.setSnapshotDate(LocalDate.parse(root.getString("snapshotDate")));
        }
        result.setItemCount(root.getInteger("itemCount"));
        result.setIndustryCount(root.getInteger("industryCount"));
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings != null) result.setWarnings(warnings.toJavaList(String.class));
        JSONArray items = root.getJSONArray("items");
        List<QuantIndustryItemDTO> rows = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject item = items.getJSONObject(i);
                QuantIndustryItemDTO dto = new QuantIndustryItemDTO();
                dto.setSymbol(item.getString("symbol"));
                dto.setCode(item.getString("code"));
                dto.setName(item.getString("name"));
                dto.setIndustryCode(item.getString("industryCode"));
                dto.setIndustryName(item.getString("industryName"));
                dto.setClassification(item.getString("classification"));
                if (StringUtils.isNotBlank(item.getString("sourceUpdateDate"))) {
                    dto.setSourceUpdateDate(LocalDate.parse(item.getString("sourceUpdateDate")));
                }
                rows.add(dto);
            }
        }
        result.setItems(rows);
        return result;
    }

    /** 读取巨潮资讯全市场指定报告期的实际披露日。 */
    public QuantFinancialDisclosureBatchDTO getFinancialDisclosures(
            LocalDate reportDate, boolean forceRefresh) {
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/security/financial-disclosures")
                .queryParam("reportDate", reportDate)
                .queryParam("forceRefresh", forceRefresh);
        JSONObject root = exchange("/api/security/financial-disclosures", builder, industryRestTemplate);
        QuantFinancialDisclosureBatchDTO result = new QuantFinancialDisclosureBatchDTO();
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        if (StringUtils.isNotBlank(root.getString("reportDate"))) {
            result.setReportDate(LocalDate.parse(root.getString("reportDate")));
        }
        result.setItemCount(root.getInteger("itemCount"));
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings != null) result.setWarnings(warnings.toJavaList(String.class));
        JSONArray items = root.getJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject row = items.getJSONObject(i);
                QuantFinancialDisclosureBatchDTO.DisclosureItem item =
                        new QuantFinancialDisclosureBatchDTO.DisclosureItem();
                item.setCode(row.getString("code"));
                item.setName(row.getString("name"));
                if (StringUtils.isNotBlank(row.getString("reportDate"))) {
                    item.setReportDate(LocalDate.parse(row.getString("reportDate")));
                }
                if (StringUtils.isNotBlank(row.getString("disclosureDate"))) {
                    item.setDisclosureDate(LocalDate.parse(row.getString("disclosureDate")));
                }
                result.getItems().add(item);
            }
        }
        return result;
    }

    /** 一次读取指定报告期的全市场业绩指标，避免逐股请求。 */
    public QuantFinancialMetricBatchDTO getFinancialMetrics(
            LocalDate reportDate, boolean forceRefresh) {
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/security/financial-metrics")
                .queryParam("reportDate", reportDate)
                .queryParam("forceRefresh", forceRefresh);
        JSONObject root = exchange("/api/security/financial-metrics", builder, industryRestTemplate);
        QuantFinancialMetricBatchDTO result = new QuantFinancialMetricBatchDTO();
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        if (StringUtils.isNotBlank(root.getString("reportDate"))) {
            result.setReportDate(LocalDate.parse(root.getString("reportDate")));
        }
        if (StringUtils.isNotBlank(root.getString("dataTime"))) {
            result.setDataTime(LocalDateTime.parse(root.getString("dataTime").replace(' ', 'T')));
        }
        result.setItemCount(root.getInteger("itemCount"));
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings != null) result.setWarnings(warnings.toJavaList(String.class));
        JSONArray items = root.getJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject row = items.getJSONObject(i);
                QuantFinancialMetricBatchDTO.MetricItem item =
                        new QuantFinancialMetricBatchDTO.MetricItem();
                item.setCode(row.getString("code"));
                item.setName(row.getString("name"));
                if (StringUtils.isNotBlank(row.getString("reportDate"))) {
                    item.setReportDate(LocalDate.parse(row.getString("reportDate")));
                }
                item.setRoePct(row.getBigDecimal("roePct"));
                item.setRevenueGrowthPct(row.getBigDecimal("revenueGrowthPct"));
                item.setNetProfitGrowthPct(row.getBigDecimal("netProfitGrowthPct"));
                item.setGrossMarginPct(row.getBigDecimal("grossMarginPct"));
                item.setNetMarginPct(row.getBigDecimal("netMarginPct"));
                item.setDebtRatioPct(row.getBigDecimal("debtRatioPct"));
                item.setOperatingCashRevenueRatio(row.getBigDecimal("operatingCashRevenueRatio"));
                item.setIndustryName(row.getString("industryName"));
                result.getItems().add(item);
            }
        }
        return result;
    }

    /** 批量读取BaoStock逐日isST历史，连接失败时接收沪深交易所官方证据回退。 */
    public QuantSecurityStatusHistoryBatchDTO getSecurityStatusHistories(
            List<String> symbols, LocalDate startDate, LocalDate endDate, boolean forceRefresh) {
        return getSecurityStatusHistories(
                symbols, startDate, endDate, forceRefresh, Collections.emptyMap(), Collections.emptyMap());
    }

    /** 读取单只股票评分日点时市值，Python端只返回未复权价格与已生效股本的组合。 */
    public QuantMarketCapHistoryDTO getMarketCapHistory(
            String symbol, int count, boolean forceRefresh) {
        JSONObject root = exchange("/api/security/" + symbol + "/market-cap-history",
                null, count, null, forceRefresh, industryRestTemplate);
        return parseMarketCapHistory(root);
    }

    static QuantMarketCapHistoryDTO parseMarketCapHistory(JSONObject root) {
        QuantMarketCapHistoryDTO result = new QuantMarketCapHistoryDTO();
        if (root == null) return result;
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        result.setSymbol(root.getString("symbol"));
        result.setPriceBasis(root.getString("priceBasis"));
        result.setItemCount(root.getInteger("itemCount"));
        JSONArray items = root.getJSONArray("items");
        if (items == null) return result;
        for (int index = 0; index < items.size(); index++) {
            JSONObject row = items.getJSONObject(index);
            QuantMarketCapHistoryDTO.MarketCapItem item = new QuantMarketCapHistoryDTO.MarketCapItem();
            if (StringUtils.isNotBlank(row.getString("tradeDate"))) {
                item.setTradeDate(LocalDate.parse(row.getString("tradeDate")));
            }
            if (StringUtils.isNotBlank(row.getString("shareEffectiveDate"))) {
                item.setShareEffectiveDate(LocalDate.parse(row.getString("shareEffectiveDate")));
            }
            item.setTotalShares(row.getBigDecimal("totalShares"));
            item.setFloatShares(row.getBigDecimal("floatShares"));
            item.setRawClosePrice(row.getBigDecimal("rawClosePrice"));
            item.setTotalMarketValue(row.getBigDecimal("totalMarketValue"));
            item.setFloatMarketValue(row.getBigDecimal("floatMarketValue"));
            item.setPriceBasis(row.getString("priceBasis"));
            item.setReliableFlag(row.getBoolean("reliableFlag"));
            item.setQualityMessage(row.getString("qualityMessage"));
            result.getItems().add(item);
        }
        return result;
    }

    /** 按每只股票的真实上市和退市边界读取历史状态，避免向上市前或退市后请求无效数据。 */
    public QuantSecurityStatusHistoryBatchDTO getSecurityStatusHistories(
            List<String> symbols, LocalDate startDate, LocalDate endDate, boolean forceRefresh,
            Map<String, LocalDate> symbolStartDates, Map<String, LocalDate> symbolEndDates) {
        if (symbols == null || symbols.isEmpty()) return new QuantSecurityStatusHistoryBatchDTO();
        String symbolWindows = symbols.stream().filter(StringUtils::isNotBlank).map(String::trim)
                .map(symbol -> symbol + "~"
                        + (symbolStartDates == null ? null : symbolStartDates.get(symbol)) + "~"
                        + (symbolEndDates == null ? null : symbolEndDates.get(symbol)))
                .filter(value -> !value.contains("~null"))
                .collect(Collectors.joining(","));
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(
                        StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/"))
                .path("/api/security/status-history")
                .queryParam("symbols", symbols.stream().filter(StringUtils::isNotBlank)
                        .map(String::trim).collect(Collectors.joining(",")))
                .queryParam("startDate", startDate)
                .queryParam("endDate", endDate)
                .queryParam("symbolWindows", symbolWindows)
                .queryParam("forceRefresh", forceRefresh);
        JSONObject root = exchange("/api/security/status-history", builder, industryRestTemplate);
        return parseSecurityStatusHistories(root);
    }

    static QuantSecurityStatusHistoryBatchDTO parseSecurityStatusHistories(JSONObject root) {
        QuantSecurityStatusHistoryBatchDTO result = new QuantSecurityStatusHistoryBatchDTO();
        if (root == null) return result;
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        if (StringUtils.isNotBlank(root.getString("startDate"))) {
            result.setStartDate(LocalDate.parse(root.getString("startDate")));
        }
        if (StringUtils.isNotBlank(root.getString("endDate"))) {
            result.setEndDate(LocalDate.parse(root.getString("endDate")));
        }
        result.setRequestedCount(root.getInteger("requestedCount"));
        result.setSucceededCount(root.getInteger("succeededCount"));
        result.setFailedCount(root.getInteger("failedCount"));
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings != null) result.setWarnings(warnings.toJavaList(String.class));
        JSONArray items = root.getJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject row = items.getJSONObject(i);
                QuantSecurityStatusHistoryBatchDTO.SecurityHistoryItem item =
                        new QuantSecurityStatusHistoryBatchDTO.SecurityHistoryItem();
                item.setSymbol(row.getString("symbol"));
                item.setProvider(row.getString("provider"));
                item.setError(row.getString("error"));
                if (StringUtils.isNotBlank(row.getString("firstObservationDate"))) {
                    item.setFirstObservationDate(LocalDate.parse(row.getString("firstObservationDate")));
                }
                if (StringUtils.isNotBlank(row.getString("lastObservationDate"))) {
                    item.setLastObservationDate(LocalDate.parse(row.getString("lastObservationDate")));
                }
                JSONArray segments = row.getJSONArray("segments");
                if (segments != null) {
                    for (int j = 0; j < segments.size(); j++) {
                        JSONObject segmentRow = segments.getJSONObject(j);
                        QuantSecurityStatusHistoryBatchDTO.StatusSegment segment =
                                new QuantSecurityStatusHistoryBatchDTO.StatusSegment();
                        if (StringUtils.isNotBlank(segmentRow.getString("effectiveStartDate"))) {
                            segment.setEffectiveStartDate(LocalDate.parse(segmentRow.getString("effectiveStartDate")));
                        }
                        if (StringUtils.isNotBlank(segmentRow.getString("effectiveEndDate"))) {
                            segment.setEffectiveEndDate(LocalDate.parse(segmentRow.getString("effectiveEndDate")));
                        }
                        segment.setListedFlag(segmentRow.getBoolean("listedFlag"));
                        segment.setStFlag(segmentRow.getBoolean("stFlag"));
                        item.getSegments().add(segment);
                    }
                }
                result.getItems().add(item);
            }
        }
        return result;
    }

    /** 读取巨潮资讯单标的上市资料和统一行业历史。 */
    public QuantSecurityEnrichmentDTO getSecurityEnrichment(String symbol, boolean forceRefresh) {
        JSONObject root = exchange("/api/security/" + symbol + "/enrichment",
                null, null, null, forceRefresh, industryRestTemplate);
        QuantSecurityEnrichmentDTO result = new QuantSecurityEnrichmentDTO();
        result.setProvider(root.getString("provider"));
        result.setSource(root.getString("source"));
        result.setSymbol(root.getString("symbol"));
        result.setCode(root.getString("code"));
        result.setName(root.getString("name"));
        if (StringUtils.isNotBlank(root.getString("listingDate"))) {
            result.setListingDate(LocalDate.parse(root.getString("listingDate")));
        }
        result.setIndustryCode(root.getString("industryCode"));
        result.setIndustryName(root.getString("industryName"));
        result.setClassification(root.getString("classification"));
        if (StringUtils.isNotBlank(root.getString("sourceUpdateDate"))) {
            result.setSourceUpdateDate(LocalDate.parse(root.getString("sourceUpdateDate")));
        }
        JSONArray history = root.getJSONArray("historyItems");
        if (history != null) {
            for (int i = 0; i < history.size(); i++) {
                JSONObject row = history.getJSONObject(i);
                QuantSecurityEnrichmentDTO.IndustryHistoryItem item =
                        new QuantSecurityEnrichmentDTO.IndustryHistoryItem();
                if (StringUtils.isNotBlank(row.getString("effectiveStartDate"))) {
                    item.setEffectiveStartDate(LocalDate.parse(row.getString("effectiveStartDate")));
                }
                item.setIndustryCode(row.getString("industryCode"));
                item.setIndustryName(row.getString("industryName"));
                item.setClassification(row.getString("classification"));
                result.getHistoryItems().add(item);
            }
        }
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings != null) result.setWarnings(warnings.toJavaList(String.class));
        return result;
    }

    /** 按证券类型、复权方式和数量读取历史日K。 */
    public QuantKlineDataResultDTO getDailyKlines(String symbol, String securityType,
                                                   int count, String adjustType) {
        return getDailyKlines(symbol, securityType, count, adjustType, false);
    }

    /** 按需绕过Python服务缓存，人工单标的同步必须强制刷新。 */
    public QuantKlineDataResultDTO getDailyKlines(String symbol, String securityType,
                                                   int count, String adjustType, boolean forceRefresh) {
        JSONObject root = exchange("/api/security/" + symbol + "/daily",
                securityType, count, adjustType, forceRefresh);
        JSONArray items = root.getJSONArray("items");
        List<TickFlowKlineDTO> result = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                JSONObject item = items.getJSONObject(i);
                TickFlowKlineDTO dto = new TickFlowKlineDTO();
                dto.setTradeDate(LocalDate.parse(item.getString("tradeDate")));
                dto.setOpenPrice(item.getBigDecimal("openPrice"));
                dto.setHighPrice(item.getBigDecimal("highPrice"));
                dto.setLowPrice(item.getBigDecimal("lowPrice"));
                dto.setClosePrice(item.getBigDecimal("closePrice"));
                dto.setPrevClose(item.getBigDecimal("prevClose"));
                dto.setVolume(item.getLong("volume"));
                dto.setAmount(item.getBigDecimal("amount"));
                dto.setTimestamp(item.getLong("timestamp"));
                result.add(dto);
            }
        }
        return new QuantKlineDataResultDTO(result,
                StringUtils.defaultIfBlank(root.getString("source"), "AKShare"));
    }

    /** 当前环境是否启用并配置本地AKShare服务。 */
    public boolean isConfigured() {
        return config.isEnabled() && StringUtils.isNotBlank(config.getBaseUrl());
    }

    private JSONObject exchange(String path, String securityType, Integer count,
                                String adjustType, Boolean forceRefresh) {
        return exchange(path, securityType, count, adjustType, forceRefresh, restTemplate);
    }

    private JSONObject exchange(String path, String securityType, Integer count,
                                String adjustType, Boolean forceRefresh, RestTemplate requestTemplate) {
        return exchange(path, securityType, count, adjustType, forceRefresh, requestTemplate, null);
    }

    private JSONObject exchange(String path, String securityType, Integer count,
                                String adjustType, Boolean forceRefresh, RestTemplate requestTemplate,
                                LocalDate industryDate) {
        ensureConfigured();
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl).path(path);
        if (StringUtils.isNotBlank(securityType)) builder.queryParam("securityType", securityType);
        if (count != null) builder.queryParam("count", count);
        if (StringUtils.isNotBlank(adjustType)) builder.queryParam("adjustType", adjustType);
        if (forceRefresh != null) builder.queryParam("forceRefresh", forceRefresh);
        if (industryDate != null) builder.queryParam("date", industryDate);
        return exchange(path, builder, requestTemplate);
    }

    private JSONObject exchange(String path, UriComponentsBuilder builder, RestTemplate requestTemplate) {
        ensureConfigured();
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        String url = builder.build().encode().toUriString();
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        long start = System.currentTimeMillis();
        String operation = path.contains("/financial-metrics") ? "FINANCIAL_METRIC_BATCH" :
                path.contains("/financial-disclosures") ? "FINANCIAL_DISCLOSURE" :
                path.contains("/status-history") ? "SECURITY_STATUS_HISTORY" :
                path.contains("/market-cap-history") ? "MARKET_CAP_HISTORY" :
                path.contains("/enrichment") ? "SECURITY_ENRICHMENT" :
                (path.contains("/industries") ? "INDUSTRY_UNIVERSE" :
                (path.contains("convertible-bonds") ? "CONVERTIBLE_BOND_UNIVERSE" :
                (path.contains("/indexes") ? "INDEX_UNIVERSE" :
                (path.contains("/daily") ? "DAILY_KLINE" : "SECURITY_UNIVERSE"))));
        dataSourceHealthService.assertRequestAllowed(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl, operation);
        try {
            ResponseEntity<String> response = requestTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            boolean industryProvider = path.contains("/industries")
                    && ("BaoStock".equalsIgnoreCase(root == null ? null : root.getString("provider"))
                    || "Eastmoney".equalsIgnoreCase(root == null ? null : root.getString("provider"))
                    || "Sina".equalsIgnoreCase(root == null ? null : root.getString("provider")));
            boolean cninfoProvider = path.contains("/enrichment")
                    && "CNInfo".equalsIgnoreCase(root == null ? null : root.getString("provider"));
            boolean statusHistoryProvider = path.contains("/status-history")
                    && isStatusHistoryProvider(root == null ? null : root.getString("provider"));
            boolean financialDisclosureProvider = path.contains("/financial-disclosures")
                    && "CNINFO".equalsIgnoreCase(root == null ? null : root.getString("provider"));
            if (root == null || !industryProvider && !cninfoProvider && !statusHistoryProvider
                    && !financialDisclosureProvider
                    && !"AKShare".equalsIgnoreCase(root.getString("provider"))) {
                throw new BusinessException("AKShare标的同步服务返回格式异常");
            }
            recordSuccess(baseUrl, operation, start);
            if (!"DAILY_KLINE".equalsIgnoreCase(operation)) {
                recordCacheAndFallback(root);
            }
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare标的同步服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            // A daily K-line 502 is normally limited to one symbol's upstream providers.
            // The local service is still reachable, so do not open its service-wide circuit.
            if (shouldRecordHttpFailure(operation)) {
                recordFailure(baseUrl, operation, start, StringUtils.defaultIfBlank(detail, exception.getMessage()));
            }
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", operation, StringUtils.defaultIfBlank(detail, "AKShare标的同步请求失败")));
        } catch (RestClientException exception) {
            log.warn("无法连接AKShare标的同步服务：{}", exception.getClass().getSimpleName());
            recordFailure(baseUrl, operation, start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.UNAVAILABLE, "AKShare本地服务", operation, "无法连接本地AKShare服务，请确认start.bat已经启动"));
        } catch (BusinessException exception) {
            recordFailure(baseUrl, operation, start, exception.getMessage());
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", operation, exception.getMessage()));
        } catch (RuntimeException exception) {
            log.warn("AKShare标的同步响应解析失败", exception);
            recordFailure(baseUrl, operation, start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.SCHEMA_CHANGED, "AKShare本地服务", operation, "AKShare标的同步返回格式无法识别"));
        }
    }

    static boolean isStatusHistoryProvider(String provider) {
        return "BaoStock".equalsIgnoreCase(provider)
                || "EXCHANGE".equalsIgnoreCase(provider)
                || "SZSE".equalsIgnoreCase(provider)
                || "SSE".equalsIgnoreCase(provider);
    }

    static boolean shouldRecordHttpFailure(String operation) {
        return !"DAILY_KLINE".equalsIgnoreCase(operation);
    }


    private void recordCacheAndFallback(JSONObject root) {
        if (root == null) {
            return;
        }
        dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, root.getString("cacheStatus"));
        String warnings = String.valueOf(root.get("warnings"));
        if (warnings.contains("自动切换") || warnings.contains("降级") || warnings.toLowerCase().contains("fallback")) {
            dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "AKShare历史/标的公开源发生降级：" + StringUtils.abbreviate(warnings, 220));
        }
    }
    private void recordSuccess(String baseUrl, String operation, long start) {
        dataSourceHealthService.recordSuccess(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                operation, System.currentTimeMillis() - start, "标的/日K同步请求成功");
    }

    private void recordFailure(String baseUrl, String operation, long start, String error) {
        dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                operation, System.currentTimeMillis() - start, error);
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "CONFIG", "AKShare标的同步数据源未启用"));
        if (StringUtils.isBlank(config.getBaseUrl())) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "CONFIG", "请在后端YAML中配置akshare-market.base-url"));
        }
    }

    private String parseDetail(String body) {
        try {
            JSONObject root = JSON.parseObject(body);
            return root == null ? null : root.getString("detail");
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
