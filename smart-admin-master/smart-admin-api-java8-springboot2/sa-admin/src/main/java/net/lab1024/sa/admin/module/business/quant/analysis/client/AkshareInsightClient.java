package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareMarketDataClient;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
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
import java.net.URI;
import java.time.LocalDate;
import java.util.Collections;

/**
 * AKShare看盘与资讯研究统一客户端。
 *
 * <p>负责访问本地Python服务，并将连接失败、上游异常和协议错误转换为
 * 前端可读的业务异常。返回数据保持为结构化JSON数据集，由PC和移动端
 * 根据服务端返回的列定义统一渲染。</p>
 */
@Slf4j
@Service
public class AkshareInsightClient {

    @Resource
    private AkshareMarketDataConfig config;

    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(60000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    /** 查询市场热度、资金流、盘中异动或涨停复盘数据。 */
    public JSONObject getMarket(String view,
                                String scope,
                                String tradeDate,
                                String changeType,
                                Integer limit,
                                boolean forceRefresh) {
        String baseUrl = baseUrl();
        URI url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/insight/market/")
                .path(view)
                .queryParam("scope", StringUtils.defaultString(scope))
                .queryParam("tradeDate", StringUtils.defaultIfBlank(tradeDate, LocalDate.now().toString()))
                .queryParam("changeType", StringUtils.defaultIfBlank(changeType, "大笔买入"))
                .queryParam("limit", normalizeLimit(limit, 100, 500))
                .queryParam("forceRefresh", forceRefresh)
                .build()
                .encode()
                .toUri();
        return exchange(url, "AKShare看盘");
    }

    /** 查询个股基本资料、财务指标、盈利预测、研报或公告。 */
    public JSONObject getCompany(String symbol,
                                 String view,
                                 Integer limit,
                                 boolean forceRefresh) {
        String baseUrl = baseUrl();
        URI url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/insight/company/")
                .path(symbol)
                .queryParam("view", StringUtils.defaultIfBlank(view, "profile"))
                .queryParam("limit", normalizeLimit(limit, 100, 200))
                .queryParam("forceRefresh", forceRefresh)
                .build()
                .encode()
                .toUri();
        return exchange(url, "AKShare个股研究");
    }

    /** 查询聚合资讯或指定媒体来源的财经快讯。 */
    public JSONObject getNews(String keyword,
                              String keywords,
                              String tradeDate,
                              String source,
                              Integer limit,
                              boolean forceRefresh) {
        String baseUrl = baseUrl();
        URI url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/news/search")
                .queryParam("keyword", StringUtils.defaultIfBlank(keyword, "A股"))
                .queryParam("keywords", StringUtils.defaultString(keywords))
                .queryParam("tradeDate", StringUtils.defaultIfBlank(tradeDate, LocalDate.now().toString()))
                .queryParam("source", StringUtils.defaultIfBlank(source, "aggregate"))
                .queryParam("limit", normalizeLimit(limit, 50, 100))
                .queryParam("symbols", "")
                .queryParam("forceRefresh", forceRefresh)
                .build()
                .encode()
                .toUri();
        return exchange(url, "AKShare财经资讯");
    }

    private JSONObject exchange(URI url, String serviceName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        String baseUrl = StringUtils.removeEnd(StringUtils.substringBefore(url.toString(), url.getPath()), "/");
        long start = System.currentTimeMillis();
        dataSourceHealthService.assertRequestAllowed(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl, serviceName);
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null || !"AKShare".equalsIgnoreCase(root.getString("provider"))) {
                throw new BusinessException(serviceName + "返回格式异常");
            }
            dataSourceHealthService.recordSuccess(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    serviceName, System.currentTimeMillis() - start, serviceName + "请求成功");
            recordCacheAndFallback(root);
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("{}返回HTTP状态：{}", serviceName, exception.getRawStatusCode());
            String detail = StringUtils.defaultIfBlank(
                    parseDetail(exception.getResponseBodyAsString()),
                    serviceName + "请求失败"
            );
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    serviceName, System.currentTimeMillis() - start, detail);
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", serviceName, detail));
        } catch (RestClientException exception) {
            log.warn("无法连接{}：{}", serviceName, exception.getClass().getSimpleName());
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    serviceName, System.currentTimeMillis() - start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.UNAVAILABLE, "AKShare本地服务", serviceName, "无法连接本地AKShare服务，请确认start.bat已经启动"));
        } catch (BusinessException exception) {
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    serviceName, System.currentTimeMillis() - start, exception.getMessage());
            throw new BusinessException(QuantDataSourceErrorClassifier.format("AKShare本地服务", serviceName, exception.getMessage()));
        } catch (RuntimeException exception) {
            log.warn("{}响应解析失败", serviceName, exception);
            dataSourceHealthService.recordFailure(AkshareMarketDataClient.SOURCE_CODE, "AKShare本地服务", baseUrl,
                    serviceName, System.currentTimeMillis() - start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.SCHEMA_CHANGED, "AKShare本地服务", serviceName, serviceName + "返回格式无法识别"));
        }
    }

    private void recordCacheAndFallback(JSONObject root) {
        if (root == null) {
            return;
        }
        dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, root.getString("cacheStatus"));
        String warnings = String.valueOf(root.get("warnings"));
        if (warnings.contains("暂时不可用") || warnings.contains("上一次成功") || warnings.toLowerCase().contains("fallback")) {
            dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE,
                    "AKShare资讯/看盘发生降级：" + StringUtils.abbreviate(warnings, 220));
        }
    }

    private String baseUrl() {
        if (!config.isEnabled()) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "CONFIG", "AKShare数据源未启用"));
        }
        String value = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        if (StringUtils.isBlank(value)) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "CONFIG", "请在后端YAML中配置akshare-market.base-url"));
        }
        return value;
    }

    private int normalizeLimit(Integer value, int defaultValue, int maxValue) {
        return Math.max(1, Math.min(maxValue, value == null ? defaultValue : value));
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
