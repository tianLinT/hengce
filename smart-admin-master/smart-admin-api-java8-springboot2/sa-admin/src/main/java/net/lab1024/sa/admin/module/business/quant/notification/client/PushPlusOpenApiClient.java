package net.lab1024.sa.admin.module.business.quant.notification.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

/** PushPlus开放接口客户端，集中缓存AccessKey，任何密钥均不写日志或返回前端。 */
@Slf4j
@Service
public class PushPlusOpenApiClient {

    @Resource private PushPlusNotificationConfig config;
    private RestTemplate restTemplate;
    private volatile String accessKey;
    private volatile long accessKeyExpiresAt;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(3000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    public QrCodeResult createFriendQrCode(String inviteCode) {
        if (!config.isOpenApiConfigured()) {
            return QrCodeResult.failure("NOT_CONFIGURED", "PushPlus开放接口未启用或配置不完整");
        }
        QrCodeResult first = requestQrCode(inviteCode, false);
        if (first.isSuccess() || !("401".equals(first.getProviderCode()) || "403".equals(first.getProviderCode()))) {
            return first;
        }
        return requestQrCode(inviteCode, true);
    }

    private QrCodeResult requestQrCode(String inviteCode, boolean forceRefresh) {
        try {
            String key = getAccessKey(forceRefresh);
            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(config.getFriendQrCodeEndpoint())
                    .queryParam("content", inviteCode)
                    .queryParam("second", Math.max(60, Math.min(2592000, config.getFriendInviteSeconds())))
                    .queryParam("scanCount", Math.max(1, Math.min(999, config.getFriendInviteScanCount())));
            if (StringUtils.isNotBlank(config.getFriendQrCodeAppId())) {
                builder.queryParam("appId", config.getFriendQrCodeAppId().trim());
            }
            HttpHeaders headers = openApiHeaders(key);
            ResponseEntity<String> response = restTemplate.exchange(builder.build().encode().toUri(),
                    HttpMethod.GET, new HttpEntity<Void>(headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            Integer code = root == null ? null : root.getInteger("code");
            String message = root == null ? "PushPlus返回空响应" : StringUtils.defaultIfBlank(root.getString("msg"), "PushPlus未返回说明");
            Object data = root == null ? null : root.get("data");
            String url = responseText(data, "qrCodeImgUrl", "qrCodeUrl", "qrCode", "qrcode", "url", "imgUrl", "imageUrl");
            if (code != null && code == 200 && StringUtils.isNotBlank(url)) {
                return QrCodeResult.success(url);
            }
            return QrCodeResult.failure(code == null ? "UNKNOWN" : String.valueOf(code), message);
        } catch (OpenApiException exception) {
            return QrCodeResult.failure(exception.getCode(), exception.getMessage());
        } catch (RestClientException exception) {
            log.warn("PushPlus开放接口网络请求失败：{}", exception.getClass().getSimpleName());
            return QrCodeResult.failure("TRANSPORT_ERROR", "PushPlus开放接口网络请求失败");
        } catch (RuntimeException exception) {
            log.warn("PushPlus开放接口响应解析失败：{}", exception.getClass().getSimpleName());
            return QrCodeResult.failure("PARSE_ERROR", "PushPlus开放接口响应无法识别");
        }
    }

    private synchronized String getAccessKey(boolean forceRefresh) {
        long now = System.currentTimeMillis();
        long ahead = Math.max(60, config.getAccessKeyRefreshAheadSeconds()) * 1000L;
        if (!forceRefresh && StringUtils.isNotBlank(accessKey) && now + ahead < accessKeyExpiresAt) return accessKey;

        Map<String, Object> body = new HashMap<>();
        body.put("token", config.openApiToken());
        body.put("secretKey", config.getSecretKey());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        try {
            ResponseEntity<String> response = restTemplate.postForEntity(config.getAccessKeyEndpoint(),
                    new HttpEntity<>(body, headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            Integer code = root == null ? null : root.getInteger("code");
            Object data = root == null ? null : root.get("data");
            String newKey = responseText(data, "accessKey", "access_key", "key");
            Integer expiresIn = responseInteger(data, "expiresIn", "expires", "expireSeconds");
            if (code == null || code != 200 || StringUtils.isBlank(newKey)) {
                String message = root == null ? "PushPlus返回空响应" : StringUtils.defaultIfBlank(root.getString("msg"), "获取AccessKey失败");
                throw new OpenApiException(code == null ? "UNKNOWN" : String.valueOf(code), message);
            }
            accessKey = newKey;
            accessKeyExpiresAt = now + Math.max(300, expiresIn == null ? 7200 : expiresIn) * 1000L;
            return newKey;
        } catch (RestClientException exception) {
            throw new OpenApiException("TRANSPORT_ERROR", "获取PushPlus AccessKey失败");
        }
    }

    private static String responseText(Object data, String... names) {
        if (data == null) return null;
        if (data instanceof String) return StringUtils.trimToNull((String) data);
        Object json = JSON.toJSON(data);
        if (!(json instanceof JSONObject)) return null;
        JSONObject object = (JSONObject) json;
        for (String name : names) {
            String value = StringUtils.trimToNull(object.getString(name));
            if (value != null) return value;
        }
        return null;
    }

    private static Integer responseInteger(Object data, String... names) {
        if (data == null || data instanceof String) return null;
        Object json = JSON.toJSON(data);
        if (!(json instanceof JSONObject)) return null;
        JSONObject object = (JSONObject) json;
        for (String name : names) {
            Integer value = object.getInteger(name);
            if (value != null) return value;
        }
        return null;
    }

    private HttpHeaders openApiHeaders(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("access-key", key);
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        return headers;
    }

    private static class OpenApiException extends RuntimeException {
        private final String code;
        OpenApiException(String code, String message) { super(message); this.code = code; }
        String getCode() { return code; }
    }

    @Data
    public static class QrCodeResult {
        private boolean success;
        private String providerCode;
        private String providerMessage;
        private String qrCodeUrl;
        static QrCodeResult success(String url) {
            QrCodeResult result = new QrCodeResult(); result.success = true; result.providerCode = "200";
            result.providerMessage = "请求成功"; result.qrCodeUrl = url; return result;
        }
        static QrCodeResult failure(String code, String message) {
            QrCodeResult result = new QrCodeResult(); result.providerCode = code;
            result.providerMessage = message; return result;
        }
    }
}
