package net.lab1024.sa.admin.module.business.quant.notification.controller;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusFriendCallbackForm;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusFriendInviteService;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantPushPlusRecipientBindingService;
import net.lab1024.sa.base.common.annoation.NoNeedLogin;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/** PushPlus外部回调入口。官方未提供签名，因此同时校验回调密钥和一次性随机邀请码。 */
@Slf4j
@RestController
@RequestMapping("/quant/notification/pushplus/callback")
public class QuantPushPlusCallbackController {

    @Resource private PushPlusNotificationConfig config;
    @Resource private QuantPushPlusFriendInviteService inviteService;
    @Resource private QuantPushPlusRecipientBindingService bindingService;

    @NoNeedLogin
    @GetMapping("/friend")
    public Map<String, Object> verify(@RequestParam String secret) {
        verifySecret(secret); return success();
    }

    @NoNeedLogin
    @PostMapping("/friend")
    public Map<String, Object> friend(@RequestParam String secret,
            @RequestBody(required = false) QuantPushPlusFriendCallbackForm form) {
        verifySecret(secret);
        QuantPushPlusFriendInviteService.CallbackResult result = inviteService.bindCallback(form);
        if (result.isShouldTest() && result.getBindingId() != null) {
            try {
                PushPlusClient.SendResult test = bindingService.test(result.getBindingId(), "MEMBER");
                if (test.isSuccess()) bindingService.updateEnabled(result.getBindingId(), true);
            } catch (RuntimeException exception) {
                log.warn("PushPlus好友回调自动测试失败，绑定已保留待用户重试：{}", exception.getClass().getSimpleName());
            }
        }
        return success();
    }

    private void verifySecret(String actual) {
        String expected = StringUtils.trimToEmpty(config.getCallbackSecret());
        byte[] left = expected.getBytes(StandardCharsets.UTF_8);
        byte[] right = StringUtils.trimToEmpty(actual).getBytes(StandardCharsets.UTF_8);
        if (left.length == 0 || !MessageDigest.isEqual(left, right)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "invalid callback secret");
        }
    }

    private Map<String, Object> success() {
        Map<String, Object> response = new LinkedHashMap<>(); response.put("code", 200); response.put("msg", "success"); return response;
    }
}
