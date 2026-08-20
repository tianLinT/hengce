package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceHealthVO;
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
import java.time.LocalDateTime;
import java.util.Collections;

/** 调用本地AKShare Python服务，并将网络异常转换为可读业务错误。 */
@Slf4j
@Service
public class AkshareMarketDataClient {

    public static final String SOURCE_CODE = "AKSHARE";
    private static final String SOURCE_NAME = "AKShare本地服务";

    @Resource
    private AkshareMarketDataConfig config;
    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(3000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    public JSONObject getSnapshot(String symbol, String securityType, String period, boolean forceRefresh) {
        ensureConfigured();
        String baseUrl = normalizedBaseUrl();
        dataSourceHealthService.assertRequestAllowed(SOURCE_CODE, SOURCE_NAME, baseUrl, "SNAPSHOT");
        String url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/market/snapshot/")
                .path(symbol)
                .queryParam("securityType", securityType)
                .queryParam("period", period)
                .queryParam("forceRefresh", forceRefresh)
                .build()
                .encode()
                .toUriString();
        HttpHeaders headers = headers();
        long start = System.currentTimeMillis();
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null) {
                throw new BusinessException("AKShare行情服务返回空数据");
            }
            recordSuccess(baseUrl, "SNAPSHOT", start, "单标的盘中行情请求成功");
            recordCacheAndFallback(root);
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare行情服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            recordFailure(baseUrl, "SNAPSHOT", start, StringUtils.defaultIfBlank(detail, exception.getMessage()));
            throw new BusinessException(QuantDataSourceErrorClassifier.format(SOURCE_NAME, "SNAPSHOT", StringUtils.defaultIfBlank(detail, "AKShare行情服务请求失败")));
        } catch (RestClientException exception) {
            log.warn("无法连接AKShare行情服务：{}", exception.getClass().getSimpleName());
            recordFailure(baseUrl, "SNAPSHOT", start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.UNAVAILABLE, SOURCE_NAME, "SNAPSHOT", "无法连接本地AKShare服务，请确认start.bat已经启动"));
        } catch (BusinessException exception) {
            recordFailure(baseUrl, "SNAPSHOT", start, exception.getMessage());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(SOURCE_NAME, "SNAPSHOT", exception.getMessage()));
        } catch (RuntimeException exception) {
            log.warn("AKShare行情服务响应解析失败", exception);
            recordFailure(baseUrl, "SNAPSHOT", start, exception.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.SCHEMA_CHANGED, SOURCE_NAME, "SNAPSHOT", "AKShare行情返回格式无法识别"));
        }
    }

    public QuantDataSourceHealthVO probeHealth(boolean force) {
        String baseUrl = normalizedBaseUrl();
        if (!isConfigured()) {
            dataSourceHealthService.recordDisabled(SOURCE_CODE, SOURCE_NAME, baseUrl,
                    "AKShare未启用或服务地址未配置");
            return dataSourceHealthService.snapshot(SOURCE_CODE);
        }
        QuantDataSourceHealthVO current = dataSourceHealthService.snapshot(SOURCE_CODE);
        if (!force && current != null && current.getLastCheckTime() != null
                && current.getLastCheckTime().plusSeconds(Math.max(5, config.getHealthProbeCacheSeconds()))
                .isAfter(LocalDateTime.now())) {
            return current;
        }
        if (!force) {
            dataSourceHealthService.assertRequestAllowed(SOURCE_CODE, SOURCE_NAME, baseUrl, "HEALTH");
        }
        String url = UriComponentsBuilder.fromHttpUrl(baseUrl).path("/health").build().encode().toUriString();
        long start = System.currentTimeMillis();
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers()), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            String version = root == null ? "" : root.getString("akshareVersion");
            recordSuccess(baseUrl, "HEALTH", start,
                    StringUtils.isBlank(version) ? "健康检查通过" : "健康检查通过，AKShare " + version);
            recordCacheAndFallback(root);
        } catch (HttpStatusCodeException exception) {
            String detail = parseDetail(exception.getResponseBodyAsString());
            recordFailure(baseUrl, "HEALTH", start,
                    StringUtils.defaultIfBlank(detail, "HTTP " + exception.getRawStatusCode()));
        } catch (RuntimeException exception) {
            recordFailure(baseUrl, "HEALTH", start, exception.getClass().getSimpleName());
        }
        return dataSourceHealthService.snapshot(SOURCE_CODE);
    }

    public boolean isConfigured() {
        return config.isEnabled() && StringUtils.isNotBlank(config.getBaseUrl());
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, SOURCE_NAME, "CONFIG", "AKShare盘中行情数据源未启用"));
        }
        if (StringUtils.isBlank(config.getBaseUrl())) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, SOURCE_NAME, "CONFIG", "请在后端YAML中配置akshare-market.base-url"));
        }
    }

    private HttpHeaders headers() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        return headers;
    }

    private String normalizedBaseUrl() {
        return StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
    }

    private void recordSuccess(String baseUrl, String operation, long start, String note) {
        dataSourceHealthService.recordSuccess(SOURCE_CODE, SOURCE_NAME, baseUrl,
                operation, System.currentTimeMillis() - start, note);
    }

    private void recordFailure(String baseUrl, String operation, long start, String error) {
        dataSourceHealthService.recordFailure(SOURCE_CODE, SOURCE_NAME, baseUrl,
                operation, System.currentTimeMillis() - start, error);
    }


    private void recordCacheAndFallback(JSONObject root) {
        if (root == null) {
            return;
        }
        dataSourceHealthService.recordCacheStatus(SOURCE_CODE, root.getString("cacheStatus"));
        if (Boolean.TRUE.equals(root.getBoolean("stale"))) {
            dataSourceHealthService.recordCacheStatus(SOURCE_CODE, "STALE");
        }
        String warnings = String.valueOf(root.get("warnings"));
        if (warnings.contains("自动切换") || warnings.toLowerCase().contains("fallback")) {
            dataSourceHealthService.recordFallback(SOURCE_CODE, "AKShare内部公开源发生降级：" + StringUtils.abbreviate(warnings, 220));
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
