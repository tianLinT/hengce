package net.lab1024.sa.admin.module.business.quant.notification.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

/** PushPlus标准消息接口客户端，不记录或输出Token。 */
@Slf4j
@Service
public class PushPlusClient {

    @Resource private PushPlusNotificationConfig config;
    private RestTemplate restTemplate;
    private final Map<String, Long> lastRequestAt = new HashMap<>();

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, config.getConnectTimeoutMillis()));
        factory.setReadTimeout(Math.max(3000, config.getReadTimeoutMillis()));
        restTemplate = new RestTemplate(factory);
    }

    public SendResult send(String profile, String title, String content) {
        return send(profile, null, title, content);
    }

    /** to为空时发送给Token持有人；非空时定向发送给管理员的指定好友。 */
    public SendResult send(String profile, String to, String title, String content) {
        String normalizedProfile = "FREE".equalsIgnoreCase(profile) ? "FREE" : "MEMBER";
        String token = config.tokenFor(normalizedProfile);
        if (!config.isEnabled()) return SendResult.failure(normalizedProfile, "DISABLED", "PushPlus提醒未启用", false, false);
        if (StringUtils.isBlank(config.getEndpoint()) || StringUtils.isBlank(token)) {
            return SendResult.failure(normalizedProfile, "NOT_CONFIGURED", "PushPlus通道未配置", false, false);
        }
        awaitRateLimit(normalizedProfile);
        Map<String, Object> body = new HashMap<>();
        body.put("token", token);
        if (StringUtils.isNotBlank(to)) body.put("to", to.trim());
        body.put("title", title);
        body.put("content", content);
        body.put("template", StringUtils.defaultIfBlank(config.getTemplate(), "html"));
        body.put("channel", StringUtils.defaultIfBlank(config.getChannel(), "wechat"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.USER_AGENT, "HengCe-Quant-Java/1.0");
        try {
            ResponseEntity<String> response = restTemplate.postForEntity(
                    config.getEndpoint(), new HttpEntity<>(body, headers), String.class);
            JSONObject root = JSON.parseObject(response.getBody());
            if (root == null) return SendResult.failure(normalizedProfile, "EMPTY_RESPONSE", "PushPlus返回空响应", true, true);
            Integer code = root.getInteger("code");
            String message = StringUtils.defaultIfBlank(root.getString("msg"), "PushPlus未返回说明");
            if (code != null && code == 200) {
                SendResult result = SendResult.success(normalizedProfile, String.valueOf(code), message);
                result.setProviderData(root.getString("data"));
                return result;
            }
            String codeText = code == null ? "UNKNOWN" : String.valueOf(code);
            return SendResult.failure(normalizedProfile, codeText, message, false, retryableProviderCode(codeText, message));
        } catch (HttpStatusCodeException exception) {
            log.warn("PushPlus返回HTTP状态：{}", exception.getRawStatusCode());
            return SendResult.failure(normalizedProfile, "HTTP_" + exception.getRawStatusCode(),
                    "PushPlus HTTP请求失败", false, exception.getRawStatusCode() == 429 || exception.getRawStatusCode() >= 500);
        } catch (RestClientException exception) {
            log.warn("PushPlus请求异常：{}", exception.getClass().getSimpleName());
            return SendResult.failure(normalizedProfile, "TRANSPORT_ERROR",
                    "PushPlus网络请求失败，结果状态未知", true, true);
        } catch (RuntimeException exception) {
            log.warn("PushPlus响应解析异常：{}", exception.getClass().getSimpleName());
            return SendResult.failure(normalizedProfile, "PARSE_ERROR",
                    "PushPlus响应无法识别，结果状态未知", true, true);
        }
    }

    private boolean retryableProviderCode(String code, String message) {
        String value = (StringUtils.defaultString(code) + " " + StringUtils.defaultString(message)).toLowerCase();
        if ("UNKNOWN".equalsIgnoreCase(code)) return true;
        if (value.contains("限流") || value.contains("频率") || value.contains("繁忙") || value.contains("timeout")
                || value.contains("超时") || value.contains("稍后") || value.contains("too many")) {
            return true;
        }
        return code != null && code.startsWith("5");
    }

    private synchronized void awaitRateLimit(String profile) {
        long interval = "FREE".equals(profile) ? 12500L : 2100L;
        long now = System.currentTimeMillis();
        long wait = lastRequestAt.getOrDefault(profile, 0L) + interval - now;
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        lastRequestAt.put(profile, System.currentTimeMillis());
    }

    @Data
    public static class SendResult {
        private boolean success;
        private String profile;
        private String providerCode;
        private String providerMessage;
        private String providerData;
        /** true表示请求可能已送达，禁止立即切换备用Token以免重复推送。 */
        private boolean deliveryUncertain;
        /** true表示临时错误，可以进入定时重试；配置、参数和未绑定类错误不重试。 */
        private boolean retryable;

        public static SendResult success(String profile, String code, String message) {
            SendResult result = new SendResult();
            result.setSuccess(true); result.setProfile(profile); result.setProviderCode(code); result.setProviderMessage(message);
            result.setRetryable(false);
            return result;
        }

        public static SendResult failure(String profile, String code, String message, boolean uncertain) {
            return failure(profile, code, message, uncertain, uncertain);
        }

        public static SendResult failure(String profile, String code, String message, boolean uncertain, boolean retryable) {
            SendResult result = new SendResult();
            result.setSuccess(false); result.setProfile(profile); result.setProviderCode(code);
            result.setProviderMessage(message); result.setDeliveryUncertain(uncertain); result.setRetryable(retryable);
            return result;
        }
    }
}