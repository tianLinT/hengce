package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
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
import java.util.Collections;

/** 调用本地AKShare Python服务，并将网络异常转换为可读业务错误。 */
@Slf4j
@Service
public class AkshareMarketDataClient {

    @Resource
    private AkshareMarketDataConfig config;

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
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        String url = UriComponentsBuilder.fromHttpUrl(baseUrl)
                .path("/api/market/snapshot/")
                .path(symbol)
                .queryParam("securityType", securityType)
                .queryParam("period", period)
                .queryParam("forceRefresh", forceRefresh)
                .build()
                .encode()
                .toUriString();
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null) {
                throw new BusinessException("AKShare行情服务返回空数据");
            }
            return root;
        } catch (HttpStatusCodeException exception) {
            log.warn("AKShare行情服务返回HTTP状态：{}", exception.getRawStatusCode());
            String detail = parseDetail(exception.getResponseBodyAsString());
            throw new BusinessException(StringUtils.defaultIfBlank(detail, "AKShare行情服务请求失败"));
        } catch (RestClientException exception) {
            log.warn("无法连接AKShare行情服务：{}", exception.getClass().getSimpleName());
            throw new BusinessException("无法连接本地AKShare服务，请确认start.bat已经启动");
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("AKShare行情服务响应解析失败", exception);
            throw new BusinessException("AKShare行情返回格式无法识别");
        }
    }

    public boolean isConfigured() {
        return config.isEnabled() && StringUtils.isNotBlank(config.getBaseUrl());
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) {
            throw new BusinessException("AKShare盘中行情数据源未启用");
        }
        if (StringUtils.isBlank(config.getBaseUrl())) {
            throw new BusinessException("请在后端YAML中配置akshare-market.base-url");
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
