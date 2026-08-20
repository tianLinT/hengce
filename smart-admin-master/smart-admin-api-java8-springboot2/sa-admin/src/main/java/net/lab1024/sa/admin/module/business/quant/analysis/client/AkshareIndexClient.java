package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendPointVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareMarketDataClient;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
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
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 本地AKShare指数行情客户端。
 *
 * <p>负责调用Python聚合服务并转换为后台统一指数对象，不直接参与数据源降级选择。</p>
 */
@Slf4j
@Service
public class AkshareIndexClient {

    @Resource
    private AkshareMarketDataConfig config;

    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(15000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    /** 查询主要指数实时行情。 */
    public List<IndexQuoteVO> getMajorIndexQuotes() {
        JSONObject root = exchange("/api/index/quotes", null, null);
        JSONArray items = root.getJSONArray("items");
        if (items == null) {
            return Collections.emptyList();
        }
        List<IndexQuoteVO> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            IndexQuoteVO vo = new IndexQuoteVO();
            vo.setCode(item.getString("code"));
            vo.setName(item.getString("name"));
            vo.setLastPrice(decimal(item, "lastPrice"));
            vo.setChangePct(decimal(item, "changePct"));
            vo.setChangeAmount(decimal(item, "changeAmount"));
            vo.setOpenPrice(decimal(item, "openPrice"));
            vo.setHighPrice(decimal(item, "highPrice"));
            vo.setLowPrice(decimal(item, "lowPrice"));
            vo.setPrevClose(decimal(item, "prevClose"));
            vo.setAmplitude(decimal(item, "amplitude"));
            vo.setVolume(decimal(item, "volume"));
            vo.setAmount(decimal(item, "amount"));
            vo.setQuoteTime(parseDateTime(item.getString("quoteTime")));
            result.add(vo);
        }
        return result;
    }

    /** 查询指数分时、5日或历史K线走势。 */
    public IndexTrendVO getIndexTrend(String code, String period, int limit) {
        JSONObject root = exchange("/api/index/trend/" + code, period, limit);
        IndexTrendVO result = new IndexTrendVO();
        result.setCode(root.getString("code"));
        result.setName(root.getString("name"));
        result.setPeriod(root.getString("period"));
        result.setSource(root.getString("source"));
        result.setPrevClose(decimal(root, "prevClose"));
        result.setDataTime(parseDateTime(root.getString("dataTime")));
        JSONArray points = root.getJSONArray("points");
        if (points == null) {
            return result;
        }
        for (int i = 0; i < points.size(); i++) {
            JSONObject item = points.getJSONObject(i);
            IndexTrendPointVO point = new IndexTrendPointVO();
            point.setTime(item.getString("time"));
            point.setOpenPrice(decimal(item, "openPrice"));
            point.setClosePrice(decimal(item, "closePrice"));
            point.setHighPrice(decimal(item, "highPrice"));
            point.setLowPrice(decimal(item, "lowPrice"));
            point.setAveragePrice(decimal(item, "averagePrice"));
            point.setVolume(decimal(item, "volume"));
            point.setAmount(decimal(item, "amount"));
            result.getPoints().add(point);
        }
        return result;
    }

    /** 当前环境是否已启用并配置本地AKShare服务。 */
    public boolean isConfigured() {
        return config.isEnabled() && StringUtils.isNotBlank(config.getBaseUrl());
    }

    private JSONObject exchange(String path, String period, Integer limit) {
        ensureConfigured();
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(baseUrl).path(path);
        if (StringUtils.isNotBlank(period)) {
            builder.queryParam("period", period);
        }
        if (limit != null) {
            builder.queryParam("limit", limit);
        }
        String url = builder.build().encode().toUriString();
        String operation = path.contains("/trend/") ? "INDEX_TREND" : "INDEX_QUOTES";
        dataSourceHealthService.assertRequestAllowed(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl, operation);
        long start = System.currentTimeMillis();
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null || !"AKShare".equalsIgnoreCase(root.getString("provider"))) {
                throw new BusinessException("AKShare指数服务返回格式异常");
            }
            dataSourceHealthService.recordSuccess(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    operation, System.currentTimeMillis() - start, "指数行情请求成功");
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare指数服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    operation, System.currentTimeMillis() - start, StringUtils.defaultIfBlank(detail, exception.getMessage()));
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", operation, StringUtils.defaultIfBlank(detail, "AKShare指数服务请求失败")));
        } catch (RestClientException exception) {
            log.warn("无法连接AKShare指数服务：{}", exception.getClass().getSimpleName());
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    operation, System.currentTimeMillis() - start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.UNAVAILABLE, "AKShare本地服务", operation, "无法连接本地AKShare服务，请确认start.bat已经启动"));
        } catch (BusinessException exception) {
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    operation, System.currentTimeMillis() - start, exception.getMessage());
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", operation, exception.getMessage()));
        } catch (RuntimeException exception) {
            log.warn("AKShare指数服务响应解析失败", exception);
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    operation, System.currentTimeMillis() - start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.SCHEMA_CHANGED, "AKShare本地服务", operation, "AKShare指数行情返回格式无法识别"));
        }
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "INDEX", "AKShare指数数据源未启用"));
        }
        if (StringUtils.isBlank(config.getBaseUrl())) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "INDEX", "请在后端YAML中配置akshare-market.base-url"));
        }
    }

    private BigDecimal decimal(JSONObject item, String field) {
        Object value = item.get(field);
        return value == null || StringUtils.isBlank(String.valueOf(value))
                ? null : new BigDecimal(String.valueOf(value));
    }

    private LocalDateTime parseDateTime(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return LocalDateTime.parse(value.replace(' ', 'T'));
        } catch (RuntimeException ignored) {
            return null;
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
