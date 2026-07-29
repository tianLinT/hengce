package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.config.EtfCapitalDataConfig;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 读取 ETF 资金跟踪站点公开 JSON，并提供限时缓存与失败回退。 */
@Slf4j
@Service
public class EtfCapitalPublicDataClient {

    private static final String UNIVERSE_PATH = "data/universe.json";
    private static final String ETF_PATH_PREFIX = "data/etfs/";

    @Resource
    private RestTemplate restTemplate;
    @Resource
    private EtfCapitalDataConfig config;

    private final Map<String, CacheValue> cache = new ConcurrentHashMap<>();

    public JSONArray getUniverse() {
        Object value = fetch(UNIVERSE_PATH);
        if (!(value instanceof JSONArray)) {
            throw new BusinessException("ETF资金数据源证券清单格式异常");
        }
        return (JSONArray) value;
    }

    public JSONObject getEtfPayload(String code) {
        if (!StringUtils.defaultString(code).matches("\\d{6}")) {
            throw new BusinessException("ETF代码格式不正确");
        }
        Object value = fetch(ETF_PATH_PREFIX + code + ".json");
        if (!(value instanceof JSONObject)) {
            throw new BusinessException("ETF资金数据详情格式异常");
        }
        return (JSONObject) value;
    }

    private Object fetch(String path) {
        if (!config.isEnabled()) {
            throw new BusinessException("ETF资金与国家队持仓数据源未启用");
        }
        LocalDateTime now = LocalDateTime.now();
        CacheValue current = cache.get(path);
        if (current != null && current.expireAt.isAfter(now)) {
            return current.payload;
        }
        synchronized (cache) {
            current = cache.get(path);
            if (current != null && current.expireAt.isAfter(now)) {
                return current.payload;
            }
            try {
                Object payload = request(path);
                cache.put(path, new CacheValue(payload, now.plusMinutes(Math.max(1, config.getCacheMinutes()))));
                return payload;
            } catch (RuntimeException exception) {
                if (current != null) {
                    log.warn("ETF资金公开数据更新失败，继续使用后端旧缓存：{}", path);
                    return current.payload;
                }
                throw exception;
            }
        }
    }

    private Object request(String path) {
        String baseUrl = StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
        if (StringUtils.isBlank(baseUrl)) {
            throw new BusinessException("ETF资金数据源地址未配置");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0 HengceQuant/1.0");
        try {
            ResponseEntity<String> response = restTemplate.exchange(baseUrl + "/" + path,
                    HttpMethod.GET, new HttpEntity<>(headers), String.class);
            Object payload = JSON.parse(response.getBody());
            if (payload == null) {
                throw new BusinessException("ETF资金数据源返回空数据");
            }
            return payload;
        } catch (RestClientException exception) {
            log.warn("ETF资金公开数据调用失败：{}", path, exception);
            throw new BusinessException("ETF资金公开数据源暂时不可用");
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("ETF资金公开数据解析失败：{}", path, exception);
            throw new BusinessException("ETF资金公开数据格式无法识别");
        }
    }

    private static class CacheValue {
        private final Object payload;
        private final LocalDateTime expireAt;

        private CacheValue(Object payload, LocalDateTime expireAt) {
            this.payload = payload;
            this.expireAt = expireAt;
        }
    }
}
