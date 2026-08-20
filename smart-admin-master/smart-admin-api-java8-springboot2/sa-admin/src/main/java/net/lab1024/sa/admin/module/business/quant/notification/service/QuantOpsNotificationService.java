package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/**
 * 管理员运维类 PushPlus 通知。
 *
 * <p>和普通用户持仓提醒分开：运维消息默认发给 PushPlus Token 持有人，
 * 用 t_quant_push_notification 做审计和去重，避免系统异常时反复轰炸微信。</p>
 */
@Slf4j
@Service
public class QuantOpsNotificationService {

    private static final String STATUS_SENT = "SENT";
    private static final String STATUS_FAILED = "FAILED";
    private static final String EVENT_TYPE = "OPS_ALERT";

    @Resource
    private PushPlusNotificationConfig config;
    @Resource
    private PushPlusClient pushPlusClient;
    @Resource
    private QuantPushNotificationDao notificationDao;

    public boolean notifyAdmin(String alertType, String severity, String title, String content, String dedupKey) {
        if (!config.isEnabled()) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        String safeDedupKey = StringUtils.abbreviate("ops:" + StringUtils.defaultIfBlank(dedupKey, title), 100);
        Long existed = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getDedupKey, safeDedupKey)
                .ge(QuantPushNotificationEntity::getCreateTime,
                        now.minusMinutes(Math.max(5, config.getDuplicateWindowMinutes()))));
        if (existed != null && existed > 0) {
            return false;
        }

        QuantPushNotificationEntity record = new QuantPushNotificationEntity();
        record.setRecipientType("OWNER");
        record.setRecipientMask("PushPlus管理员本人");
        record.setEmployeeId(config.getOwnerEmployeeId());
        record.setEventType(EVENT_TYPE);
        record.setSeverity(StringUtils.defaultIfBlank(severity, "WARN"));
        record.setDedupKey(safeDedupKey);
        record.setSignalAction(StringUtils.abbreviate(StringUtils.defaultIfBlank(alertType, "SYSTEM_RISK"), 32));
        record.setSignalLabel("运维告警");
        record.setTitle(StringUtils.abbreviate(StringUtils.defaultIfBlank(title, "衡策量化系统告警"), 200));
        record.setContent(content);
        record.setChannelProfile(config.primaryProfile());
        record.setStatus("PENDING");
        record.setAttemptCount(0);
        record.setValidUntil(now.plusHours(2));
        record.setCreateTime(now);
        record.setUpdateTime(now);
        try {
            notificationDao.insert(record);
        } catch (DuplicateKeyException duplicateKeyException) {
            return false;
        } catch (RuntimeException exception) {
            log.warn("运维通知审计记录写入失败：{}", exception.getMessage());
            return false;
        }

        PushPlusClient.SendResult result = pushPlusClient.send(record.getChannelProfile(), record.getTitle(), record.getContent());
        if (!result.isSuccess() && !result.isDeliveryUncertain() && "MEMBER".equals(record.getChannelProfile())
                && config.isFreeFallbackEnabled() && config.hasDistinctFreeToken()) {
            result = pushPlusClient.send("FREE", record.getTitle(), record.getContent());
        }
        record.setAttemptCount(1);
        record.setChannelProfile(result.getProfile());
        record.setProviderCode(StringUtils.abbreviate(result.getProviderCode(), 32));
        record.setProviderMessage(StringUtils.abbreviate(result.getProviderMessage(), 500));
        record.setStatus(result.isSuccess() ? STATUS_SENT : STATUS_FAILED);
        record.setSentTime(result.isSuccess() ? now : null);
        if (!result.isSuccess()) {
            String suffix = result.isDeliveryUncertain() ? "；请求结果未知，为避免重复告警暂不自动重试"
                    : (result.isRetryable() ? "；临时失败，等待下一次运维检查再次触发" : "；参数/配置类错误不自动重试");
            record.setProviderMessage(StringUtils.abbreviate(StringUtils.defaultString(record.getProviderMessage()) + suffix, 500));
        }
        record.setNextRetryTime(null);
        record.setUpdateTime(LocalDateTime.now());
        try {
            notificationDao.updateById(record);
        } catch (RuntimeException exception) {
            log.warn("运维通知发送结果更新失败：{}", exception.getMessage());
        }
        return result.isSuccess();
    }


    private String formatOpsTitle(String alertType, String title) {
        String safeTitle = StringUtils.defaultIfBlank(title, "衡策量化系统告警");
        String category = opsCategory(alertType);
        if (safeTitle.startsWith("【") || safeTitle.startsWith("[")) return safeTitle;
        return "【恒策量化·" + category + "】" + safeTitle;
    }

    private String opsCategory(String alertType) {
        String type = StringUtils.defaultString(alertType).toUpperCase();
        if (type.contains("DATA") || type.contains("SOURCE") || type.contains("SYNC") || type.contains("SECURITY")) return "数据异常";
        return "系统异常";
    }
    public String htmlLine(String label, Object value) {
        return "<p><b>" + escape(label) + "：</b>" + escape(StringUtils.defaultString(value == null ? null : String.valueOf(value), "-")) + "</p>";
    }

    private String escape(String text) {
        return StringUtils.defaultString(text)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
