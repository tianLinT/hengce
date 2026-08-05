package net.lab1024.sa.admin.module.system.weixin.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.system.weixin.config.WeixinMiniProgramConfig;
import net.lab1024.sa.admin.module.system.weixin.domain.vo.WeixinIdentity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;

/** 仅在服务端使用 AppSecret 调用微信 jscode2session。 */
@Slf4j
@Service
public class WeixinSessionClient {
    @Resource private WeixinMiniProgramConfig config;
    private RestTemplate restTemplate;

    @PostConstruct
    public void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        restTemplate = new RestTemplate(factory);
    }

    public WeixinIdentity exchange(String code) {
        if (!config.isEnabled() || StringUtils.isAnyBlank(config.getAppId(), config.getAppSecret(), config.getSessionUrl())) {
            throw new BusinessException("微信小程序登录尚未配置");
        }
        String url = UriComponentsBuilder.fromHttpUrl(config.getSessionUrl())
                .queryParam("appid", config.getAppId()).queryParam("secret", config.getAppSecret())
                .queryParam("js_code", code).queryParam("grant_type", "authorization_code")
                .build().encode().toUriString();
        try {
            JSONObject response = JSON.parseObject(restTemplate.getForObject(url, String.class));
            if (response == null || response.getIntValue("errcode") != 0 || StringUtils.isBlank(response.getString("openid"))) {
                int errCode = response == null ? -1 : response.getIntValue("errcode");
                log.warn("微信登录凭证交换失败，errcode={}", errCode);
                throw new BusinessException("微信登录凭证无效或已过期，请重试");
            }
            WeixinIdentity identity = new WeixinIdentity();
            identity.setAppId(config.getAppId());
            identity.setOpenId(response.getString("openid"));
            identity.setUnionId(response.getString("unionid"));
            return identity;
        } catch (RestClientException exception) {
            log.warn("微信登录服务暂时不可用：{}", exception.getClass().getSimpleName());
            throw new BusinessException("微信登录服务暂时不可用，请稍后重试");
        }
    }
}

