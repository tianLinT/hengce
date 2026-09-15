package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class TickFlowClient {

    public static final String SOURCE_CODE = "TICKFLOW";
    private static final String SOURCE_NAME = "TickFlow行情服务";
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");

    @Resource
    private RestTemplate restTemplate;

    @Resource
    private TickFlowConfig config;

    @Resource
    private TickFlowRateLimiter rateLimiter;

    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    public List<String> getUniverseSymbols(String universeId) {
        JSONObject root = get("/v1/universes/" + universeId);
        JSONObject data = root.getJSONObject("data");
        return data == null || data.getJSONArray("symbols") == null
                ? Collections.emptyList()
                : data.getJSONArray("symbols").toJavaList(String.class);
    }

    public List<TickFlowInstrumentDTO> getInstruments(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Object> body = new HashMap<>();
        body.put("symbols", symbols);
        JSONObject root = post("/v1/instruments", body);
        JSONArray data = root.getJSONArray("data");
        List<TickFlowInstrumentDTO> result = new ArrayList<>();
        if (data == null) {
            return result;
        }
        for (int i = 0; i < data.size(); i++) {
            JSONObject item = data.getJSONObject(i);
            TickFlowInstrumentDTO dto = new TickFlowInstrumentDTO();
            dto.setSymbol(item.getString("symbol"));
            dto.setCode(item.getString("code"));
            dto.setName(item.getString("name"));
            dto.setType(item.getString("type"));
            dto.setExchange(item.getString("exchange"));
            dto.setRegion(item.getString("region"));
            JSONObject ext = item.getJSONObject("ext");
            if (ext != null && StringUtils.isNotBlank(ext.getString("listing_date"))) {
                try {
                    dto.setListingDate(LocalDate.parse(ext.getString("listing_date")));
                } catch (DateTimeParseException ignored) {
                    log.warn("TickFlow上市日期格式无法解析: {}", ext.getString("listing_date"));
                }
            }
            result.add(dto);
        }
        return result;
    }

    public List<RealtimeQuoteVO> getRealtimeQuotes(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Object> body = new HashMap<>();
        body.put("symbols", symbols);
        JSONObject root = post("/v1/quotes", body);
        JSONArray data = root.getJSONArray("data");
        List<RealtimeQuoteVO> result = new ArrayList<>();
        if (data == null) {
            return result;
        }
        for (int i = 0; i < data.size(); i++) {
            JSONObject item = data.getJSONObject(i);
            RealtimeQuoteVO quote = new RealtimeQuoteVO();
            quote.setSymbol(item.getString("symbol"));
            quote.setLastPrice(item.getBigDecimal("last_price"));
            quote.setPrevClose(item.getBigDecimal("prev_close"));
            quote.setOpenPrice(item.getBigDecimal("open"));
            quote.setHighPrice(item.getBigDecimal("high"));
            quote.setLowPrice(item.getBigDecimal("low"));
            quote.setBid1Price(item.getBigDecimal("bid1_price"));
            quote.setBid1Volume(item.getLong("bid1_volume"));
            quote.setAsk1Price(item.getBigDecimal("ask1_price"));
            quote.setAsk1Volume(item.getLong("ask1_volume"));
            quote.setLimitOrderRatio(item.getBigDecimal("limit_order_ratio"));
            quote.setVolume(item.getLong("volume"));
            quote.setAmount(item.getBigDecimal("amount"));
            quote.setSession(item.getString("session"));
            quote.setSourceTimestamp(item.getLong("timestamp"));
            if (quote.getSourceTimestamp() != null) {
                quote.setQuoteTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(quote.getSourceTimestamp()), CHINA_ZONE));
            }
            JSONObject ext = item.getJSONObject("ext");
            if (ext != null) {
                quote.setSecurityName(ext.getString("name"));
                quote.setChangePct(ext.getBigDecimal("change_pct"));
                quote.setChangeAmount(ext.getBigDecimal("change_amount"));
                quote.setAmplitude(ext.getBigDecimal("amplitude"));
                quote.setTurnoverRate(ext.getBigDecimal("turnover_rate"));
            }
            result.add(quote);
        }
        return result;
    }

    public List<TickFlowKlineDTO> getDailyKlines(String symbol, int count, String adjustType) {
        String url = UriComponentsBuilder.fromHttpUrl(config.getBaseUrl() + "/v1/klines")
                .queryParam("symbol", symbol)
                .queryParam("period", "1d")
                .queryParam("count", Math.min(Math.max(count, 1), 10_000))
                .queryParam("adjust", adjustType)
                .toUriString();
        JSONObject root = exchange(url, HttpMethod.GET, null, "DAILY_KLINE");
        JSONObject data = root.getJSONObject("data");
        if (data == null) {
            return Collections.emptyList();
        }
        JSONArray timestamps = data.getJSONArray("timestamp");
        JSONArray opens = data.getJSONArray("open");
        JSONArray highs = data.getJSONArray("high");
        JSONArray lows = data.getJSONArray("low");
        JSONArray closes = data.getJSONArray("close");
        JSONArray prevCloses = data.getJSONArray("prev_close");
        JSONArray volumes = data.getJSONArray("volume");
        JSONArray amounts = data.getJSONArray("amount");
        List<TickFlowKlineDTO> result = new ArrayList<>();
        if (timestamps == null) {
            return result;
        }
        for (int i = 0; i < timestamps.size(); i++) {
            Long timestamp = timestamps.getLong(i);
            TickFlowKlineDTO dto = new TickFlowKlineDTO();
            dto.setTimestamp(timestamp);
            dto.setTradeDate(Instant.ofEpochMilli(timestamp).atZone(CHINA_ZONE).toLocalDate());
            dto.setOpenPrice(decimalAt(opens, i));
            dto.setHighPrice(decimalAt(highs, i));
            dto.setLowPrice(decimalAt(lows, i));
            dto.setClosePrice(decimalAt(closes, i));
            dto.setPrevClose(decimalAt(prevCloses, i));
            dto.setVolume(volumes == null || volumes.get(i) == null ? null : volumes.getLong(i));
            dto.setAmount(decimalAt(amounts, i));
            result.add(dto);
        }
        return result;
    }

    private BigDecimal decimalAt(JSONArray array, int index) {
        return array == null || index >= array.size() || array.get(index) == null ? null : array.getBigDecimal(index);
    }

    private JSONObject get(String path) {
        return exchange(config.getBaseUrl() + path, HttpMethod.GET, null, operation(path));
    }

    private JSONObject post(String path, Object body) {
        return exchange(config.getBaseUrl() + path, HttpMethod.POST, body, operation(path));
    }

    private JSONObject exchange(String url, HttpMethod method, Object body, String operation) {
        validateConfig();
        String baseUrl = normalizedBaseUrl();
        dataSourceHealthService.assertRequestAllowed(SOURCE_CODE, SOURCE_NAME, baseUrl, operation);
        if ("DAILY_KLINE".equals(operation)) {
            rateLimiter.acquireBlocking();
        } else {
            rateLimiter.acquire();
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", config.getApiKey());
        long start = System.currentTimeMillis();
        try {
            ResponseEntity<String> response = restTemplate.exchange(url, method, new HttpEntity<>(body, headers), String.class);
            JSONObject root = JSONObject.parseObject(response.getBody());
            if (root == null) {
                throw new BusinessException("TickFlow返回空响应");
            }
            recordSuccess(baseUrl, operation, start);
            return root;
        } catch (HttpStatusCodeException e) {
            log.error("TickFlow调用失败, status={}, body={}", e.getRawStatusCode(), e.getResponseBodyAsString());
            String message;
            if (e.getRawStatusCode() == 429) {
                message = "TickFlow调用频率超限，请稍后重试";
            } else if (e.getRawStatusCode() == 401 || e.getRawStatusCode() == 403) {
                message = "TickFlow API Key无效或当前套餐无接口权限";
            } else {
                message = "TickFlow行情服务暂时不可用";
            }
            recordFailure(baseUrl, operation, start, "HTTP " + e.getRawStatusCode() + " " + message);
            throw new BusinessException(QuantDataSourceErrorClassifier.format(SOURCE_NAME, operation, message));
        } catch (RestClientException e) {
            log.error("TickFlow网络调用异常", e);
            recordFailure(baseUrl, operation, start, e.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.UNAVAILABLE, SOURCE_NAME, operation, "无法连接TickFlow行情服务"));
        } catch (BusinessException e) {
            recordFailure(baseUrl, operation, start, e.getMessage());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(SOURCE_NAME, operation, e.getMessage()));
        } catch (RuntimeException e) {
            log.error("TickFlow响应解析异常", e);
            recordFailure(baseUrl, operation, start, e.getClass().getSimpleName());
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.SCHEMA_CHANGED, SOURCE_NAME, operation, "TickFlow返回格式无法识别"));
        }
    }

    private String operation(String path) {
        if (path == null) return "UNKNOWN";
        if (path.contains("/quotes")) return "REALTIME_QUOTES";
        if (path.contains("/instruments")) return "INSTRUMENTS";
        if (path.contains("/universes")) return "UNIVERSE";
        if (path.contains("/klines")) return "DAILY_KLINE";
        return "REQUEST";
    }

    private void recordSuccess(String baseUrl, String operation, long start) {
        dataSourceHealthService.recordSuccess(SOURCE_CODE, SOURCE_NAME, baseUrl,
                operation, System.currentTimeMillis() - start, operation + "请求成功");
    }

    private void recordFailure(String baseUrl, String operation, long start, String error) {
        dataSourceHealthService.recordFailure(SOURCE_CODE, SOURCE_NAME, baseUrl,
                operation, System.currentTimeMillis() - start, error);
    }

    private String normalizedBaseUrl() {
        return StringUtils.removeEnd(StringUtils.trimToEmpty(config.getBaseUrl()), "/");
    }

    private void validateConfig() {
        String baseUrl = normalizedBaseUrl();
        if (!config.isEnabled()) {
            dataSourceHealthService.recordDisabled(SOURCE_CODE, SOURCE_NAME, baseUrl, "TickFlow数据源未启用");
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, SOURCE_NAME, "CONFIG", "TickFlow数据源未启用"));
        }
        if (StringUtils.isBlank(config.getApiKey())) {
            dataSourceHealthService.recordDisabled(SOURCE_CODE, SOURCE_NAME, baseUrl, "tickflow.api-key未配置");
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, SOURCE_NAME, "CONFIG", "请先在后端YAML中配置tickflow.api-key"));
        }
    }
}
