package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusOpenApiClient;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushPlusFriendInviteDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusFriendInviteEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusRecipientBindingEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusFriendCallbackForm;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusSelfBindingVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/** 生成一人一码二维码，并使用回调中的一次性邀请码自动绑定对应系统用户。 */
@Service
public class QuantPushPlusFriendInviteService {

    private static final String PENDING = "PENDING";
    private static final String BOUND = "BOUND";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Resource private QuantPushPlusFriendInviteDao inviteDao;
    @Resource private QuantPushPlusRecipientBindingService bindingService;
    @Resource private PushPlusNotificationConfig config;
    @Resource private PushPlusOpenApiClient openApiClient;

    public QuantPushPlusSelfBindingVO selfStatus(Long employeeId) {
        QuantPushPlusRecipientBindingEntity binding = bindingService.getByEmployee(employeeId);
        QuantPushPlusFriendInviteEntity invite = latestInvite(employeeId);
        expireIfNecessary(invite);
        return toSelfVO(employeeId, binding, invite);
    }

    public QuantPushPlusSelfBindingVO createInvite(Long employeeId) {
        if (config.isOwnerEmployee(employeeId)) throw new BusinessException("管理员本人直接使用发送Token，不需要好友二维码");
        if (!config.isOpenApiConfigured()) {
            throw new BusinessException("PushPlus扫码绑定尚未启用，请管理员配置开放接口、回调密钥和安全IP");
        }
        cancelPending(employeeId, "已生成新的二维码");
        LocalDateTime now = LocalDateTime.now();
        QuantPushPlusFriendInviteEntity invite = new QuantPushPlusFriendInviteEntity();
        invite.setEmployeeId(employeeId);
        invite.setInviteCode(randomCode());
        invite.setInviteStatus(PENDING);
        invite.setExpireTime(now.plusSeconds(Math.max(60, config.getFriendInviteSeconds())));
        invite.setScanCount(Math.max(1, config.getFriendInviteScanCount()));
        invite.setCreatedBy(employeeId);
        invite.setCreateTime(now);
        invite.setUpdateTime(now);
        inviteDao.insert(invite);

        PushPlusOpenApiClient.QrCodeResult result = openApiClient.createFriendQrCode(invite.getInviteCode());
        if (!result.isSuccess()) {
            invite.setInviteStatus("FAILED");
            invite.setFailureReason(truncate(result.getProviderMessage(), 500));
            invite.setUpdateTime(LocalDateTime.now());
            inviteDao.updateById(invite);
            throw new BusinessException(StringUtils.defaultIfBlank(result.getProviderMessage(), "生成PushPlus好友二维码失败"));
        }
        invite.setQrCodeUrl(result.getQrCodeUrl());
        invite.setUpdateTime(LocalDateTime.now());
        inviteDao.updateById(invite);
        return toSelfVO(employeeId, bindingService.getByEmployee(employeeId), invite);
    }

    public QuantPushPlusSelfBindingVO cancelCurrent(Long employeeId) {
        cancelPending(employeeId, "用户主动取消");
        return selfStatus(employeeId);
    }

    @Transactional(rollbackFor = Exception.class)
    public CallbackResult bindCallback(QuantPushPlusFriendCallbackForm form) {
        if (form == null || !"add_friend".equalsIgnoreCase(StringUtils.trimToEmpty(form.getEvent()))) {
            return CallbackResult.ignored();
        }
        String code = StringUtils.trimToNull(form.getQrCode());
        if (code == null || code.length() > 100 || form.getFriendInfo() == null) return CallbackResult.ignored();
        QuantPushPlusFriendInviteEntity invite = inviteDao.selectOne(
                new LambdaQueryWrapper<QuantPushPlusFriendInviteEntity>()
                        .eq(QuantPushPlusFriendInviteEntity::getInviteCode, code).last("LIMIT 1 FOR UPDATE"));
        if (invite == null) return CallbackResult.ignored();
        if (BOUND.equals(invite.getInviteStatus())) return CallbackResult.alreadyBound(invite.getBoundBindingId());
        if (!PENDING.equals(invite.getInviteStatus())) return CallbackResult.ignored();
        LocalDateTime now = LocalDateTime.now();
        if (invite.getExpireTime() == null || !invite.getExpireTime().isAfter(now)) {
            invite.setInviteStatus("EXPIRED"); invite.setFailureReason("二维码已过期"); invite.setUpdateTime(now);
            inviteDao.updateById(invite); return CallbackResult.ignored();
        }
        String token = normalizeToken(form.getFriendInfo().getToken());
        if (token == null) {
            invite.setInviteStatus("FAILED"); invite.setFailureReason("回调未包含有效好友令牌"); invite.setUpdateTime(now);
            inviteDao.updateById(invite); return CallbackResult.ignored();
        }
        String friendName = StringUtils.defaultIfBlank(StringUtils.trimToNull(form.getFriendInfo().getNickName()), "微信好友");
        Long bindingId = bindingService.bindFromInvite(invite.getEmployeeId(), token, friendName);
        invite.setInviteStatus(BOUND);
        invite.setPushplusFriendId(form.getFriendInfo().getFriendId());
        invite.setFriendName(truncate(friendName, 50));
        invite.setFriendTokenMasked(maskToken(token));
        invite.setCallbackPayload(redactedPayload(form));
        invite.setBoundBindingId(bindingId);
        invite.setBoundTime(now);
        invite.setFailureReason(null);
        invite.setUpdateTime(now);
        inviteDao.updateById(invite);
        return CallbackResult.bound(bindingId);
    }

    private QuantPushPlusFriendInviteEntity latestInvite(Long employeeId) {
        return inviteDao.selectOne(new LambdaQueryWrapper<QuantPushPlusFriendInviteEntity>()
                .eq(QuantPushPlusFriendInviteEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantPushPlusFriendInviteEntity::getInviteId).last("LIMIT 1"));
    }

    private void cancelPending(Long employeeId, String reason) {
        List<QuantPushPlusFriendInviteEntity> pending = inviteDao.selectList(
                new LambdaQueryWrapper<QuantPushPlusFriendInviteEntity>()
                        .eq(QuantPushPlusFriendInviteEntity::getEmployeeId, employeeId)
                        .eq(QuantPushPlusFriendInviteEntity::getInviteStatus, PENDING));
        LocalDateTime now = LocalDateTime.now();
        for (QuantPushPlusFriendInviteEntity item : pending) {
            item.setInviteStatus("CANCELLED"); item.setFailureReason(reason); item.setUpdateTime(now); inviteDao.updateById(item);
        }
    }

    private void expireIfNecessary(QuantPushPlusFriendInviteEntity invite) {
        if (invite == null || !PENDING.equals(invite.getInviteStatus()) || invite.getExpireTime() == null
                || invite.getExpireTime().isAfter(LocalDateTime.now())) return;
        invite.setInviteStatus("EXPIRED"); invite.setFailureReason("二维码已过期"); invite.setUpdateTime(LocalDateTime.now());
        inviteDao.updateById(invite);
    }

    private QuantPushPlusSelfBindingVO toSelfVO(Long employeeId, QuantPushPlusRecipientBindingEntity binding,
            QuantPushPlusFriendInviteEntity invite) {
        QuantPushPlusSelfBindingVO vo = new QuantPushPlusSelfBindingVO();
        vo.setOwner(config.isOwnerEmployee(employeeId));
        vo.setOpenApiAvailable(config.isOpenApiConfigured());
        if (binding != null) {
            vo.setBindingId(binding.getBindingId()); vo.setRecipientType(binding.getRecipientType());
            vo.setFriendName(binding.getFriendName()); vo.setFriendTokenMasked(maskToken(binding.getFriendToken()));
            vo.setEnabledFlag(binding.getEnabledFlag()); vo.setVerifiedFlag(binding.getVerifiedFlag());
            vo.setLastTestStatus(binding.getLastTestStatus()); vo.setLastTestMessage(binding.getLastTestMessage());
            vo.setLastTestTime(binding.getLastTestTime());
        }
        if (invite != null) {
            vo.setInviteId(invite.getInviteId()); vo.setInviteStatus(invite.getInviteStatus());
            if (PENDING.equals(invite.getInviteStatus())) vo.setQrCodeUrl(invite.getQrCodeUrl());
            vo.setInviteExpireTime(invite.getExpireTime()); vo.setInviteFailureReason(invite.getFailureReason());
        }
        return vo;
    }

    private String randomCode() {
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String normalizeToken(String value) {
        String token = StringUtils.trimToNull(value);
        if (token == null || token.length() > 128 || token.matches(".*\\s+.*")) return null;
        return token;
    }

    private String redactedPayload(QuantPushPlusFriendCallbackForm form) {
        JSONObject root = new JSONObject(true); root.put("event", form.getEvent()); root.put("qrCode", "[REDACTED]");
        JSONObject friend = new JSONObject(true); friend.put("friendId", form.getFriendInfo().getFriendId());
        friend.put("isFollow", form.getFriendInfo().getIsFollow()); friend.put("nickName", form.getFriendInfo().getNickName());
        friend.put("createTime", form.getFriendInfo().getCreateTime()); root.put("friendInfo", friend);
        return root.toJSONString();
    }

    private String maskToken(String token) {
        if (StringUtils.isBlank(token)) return "--";
        String value = token.trim(); if (value.length() <= 8) return "********";
        return value.substring(0, 4) + "********" + value.substring(value.length() - 4);
    }

    private String truncate(String value, int length) {
        if (value == null) return null; return value.length() <= length ? value : value.substring(0, length);
    }

    @Data
    public static class CallbackResult {
        private Long bindingId;
        private boolean shouldTest;
        private boolean handled;
        static CallbackResult ignored() { return new CallbackResult(); }
        static CallbackResult alreadyBound(Long id) { CallbackResult value = new CallbackResult(); value.bindingId = id; value.handled = true; return value; }
        static CallbackResult bound(Long id) { CallbackResult value = alreadyBound(id); value.shouldTest = true; return value; }
    }
}
