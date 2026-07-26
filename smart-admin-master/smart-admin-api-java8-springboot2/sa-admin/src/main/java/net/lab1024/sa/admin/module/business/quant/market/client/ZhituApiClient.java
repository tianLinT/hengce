package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.ZhituApiConfig;
import net.lab1024.sa.admin.module.business.quant.market.service.ZhituApiQuotaService;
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
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;

@Slf4j
@Service
public class ZhituApiClient {

    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    @Resource
    private RestTemplate restTemplate;
    @Resource
    private ZhituApiConfig config;
    @Resource
    private ZhituApiQuotaService quotaService;

    public JSONObject getStockList() {
        return get("/hs/list/all", null, null);
    }

    public JSONObject getRealtimeQuote(String code) {
        return get("/hs/real/ssjy/" + code, null, null);
    }

    public JSONObject getCompanyProfile(String code) {
        return get("/hs/gs/gsjj/" + code, null, null);
    }

    public JSONObject getFinancialRatios(String symbol) {
        return get("/hs/fin/ratios/" + symbol, null, null);
    }

    public JSONObject getLimitPrices(String symbol, LocalDate start, LocalDate end) {
        return get("/hs/stopprice/history/" + symbol, start, end);
    }

    public JSONObject getIntradayDailyK(String symbol) {
        return get("/hs/latest/" + symbol + "/d/n", null, null, 1);
    }

    public boolean isConfigured() {
        return config.isEnabled() && StringUtils.isNotBlank(config.getToken());
    }

    private JSONObject get(String path, LocalDate start, LocalDate end) {
        return get(path, start, end, null);
    }

    private JSONObject get(String path, LocalDate start, LocalDate end, Integer limit) {
        ensureConfigured();
        quotaService.consume();
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(config.getBaseUrl())
                .path(path)
                .queryParam("token", config.getToken());
        if (start != null) builder.queryParam("st", start.format(BASIC_DATE));
        if (end != null) builder.queryParam("et", end.format(BASIC_DATE));
        if (limit != null) builder.queryParam("limit", limit);
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.setAcceptCharset(Collections.singletonList(StandardCharsets.UTF_8));
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant/1.0");
        try {
            ResponseEntity<byte[]> response = restTemplate.exchange(builder.build().encode().toUri(), HttpMethod.GET,
                    new HttpEntity<>(headers), byte[].class);
            byte[] bytes = response.getBody();
            if (bytes == null || bytes.length == 0) throw new BusinessException("知兔接口返回空数据");
            return parseResponse(bytes);
        } catch (HttpStatusCodeException e) {
            throw new BusinessException(statusMessage(e.getRawStatusCode()));
        } catch (RestClientException e) {
            // 请求 URL 按知兔协议携带 Token，日志中不能输出可能包含完整 URL 的异常消息。
            log.warn("知兔接口请求失败：{}", e.getClass().getSimpleName());
            throw new BusinessException("知兔数据源暂时不可用，请稍后重试");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("知兔接口响应解析失败", e);
            throw new BusinessException("知兔接口返回格式无法识别");
        }
    }

    JSONObject parseResponse(byte[] bytes) {
        Object payload = JSON.parse(new String(bytes, StandardCharsets.UTF_8));
        JSONObject root;
        if (payload instanceof JSONObject) {
            root = (JSONObject) payload;
        } else if (payload instanceof JSONArray) {
            root = new JSONObject();
            root.put("value", payload);
        } else {
            throw new BusinessException("知兔接口返回格式无法识别");
        }
        validateError(root);
        return root;
    }

    private void validateError(JSONObject root) {
        Integer code = root.getInteger("code");
        if (code != null && code >= 400) throw new BusinessException(statusMessage(code));
    }

    private String statusMessage(int status) {
        if (status == 401) return "知兔免费版今日请求额度已用完，请明日再试";
        if (status == 402) return "知兔Token无效，请检查后端ZHITU_TOKEN配置";
        if (status == 429) return "知兔请求过于频繁，请稍后再试";
        if (status == 404) return "知兔接口未找到对应数据";
        return "知兔接口请求失败（" + status + "）";
    }

    private void ensureConfigured() {
        if (!config.isEnabled()) throw new BusinessException("知兔数据源未启用");
        if (StringUtils.isBlank(config.getToken())) throw new BusinessException("请在后端环境变量ZHITU_TOKEN中配置知兔证书");
    }
}
