package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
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

/**
 * 本地AKShare标的清单与历史日K客户端。
 *
 * <p>Python服务负责新浪、腾讯和东方财富公开源之间的选择；本客户端只校验协议并转换为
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

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(20000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    /** 一次读取全部A股和ETF主数据。 */
    public List<TickFlowInstrumentDTO> getAllInstruments() {
        JSONObject root = exchange("/api/security/universe", null, null, null, null);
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
            dto.setType(item.getString("type"));
            dto.setExchange(item.getString("exchange"));
            dto.setRegion(item.getString("region"));
            if (StringUtils.isNotBlank(item.getString("listingDate"))) {
                dto.setListingDate(LocalDate.parse(item.getString("listingDate")));
            }
            result.add(dto);
        }
        return result;
    }


    /** 读取可转债主数据清单。 */
    public List<TickFlowInstrumentDTO> getConvertibleBonds() {
        JSONObject root = exchange("/api/security/convertible-bonds", null, null, null, false);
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
        JSONObject root = exchange("/api/security/indexes", null, null, null, false);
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
        ensureConfigured();
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl).path(path);
        if (StringUtils.isNotBlank(securityType)) builder.queryParam("securityType", securityType);
        if (count != null) builder.queryParam("count", count);
        if (StringUtils.isNotBlank(adjustType)) builder.queryParam("adjustType", adjustType);
        if (forceRefresh != null) builder.queryParam("forceRefresh", forceRefresh);
        String url = builder.build().encode().toUriString();
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        long start = System.currentTimeMillis();
        String operation = path.contains("convertible-bonds") ? "CONVERTIBLE_BOND_UNIVERSE" : (path.contains("/indexes") ? "INDEX_UNIVERSE" : (path.contains("/daily") ? "DAILY_KLINE" : "SECURITY_UNIVERSE"));
        dataSourceHealthService.assertRequestAllowed(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl, operation);
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null || !"AKShare".equalsIgnoreCase(root.getString("provider"))) {
                throw new BusinessException("AKShare标的同步服务返回格式异常");
            }
            recordSuccess(baseUrl, operation, start);
            recordCacheAndFallback(root);
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare标的同步服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            recordFailure(baseUrl, operation, start, StringUtils.defaultIfBlank(detail, exception.getMessage()));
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


    private void recordCacheAndFallback(JSONObject root) {
        if (root == null) {
            return;
        }
        dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, root.getString("cacheStatus"));
        String warnings = String.valueOf(root.get("warnings"));
        if (warnings.contains("自动切换") || warnings.toLowerCase().contains("fallback")) {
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
