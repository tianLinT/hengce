package net.lab1024.sa.admin.module.business.quant.monitor.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.QuantResourceAlertNotifyForm;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.service.QuantOpsNotificationService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 接收服务器资源检查脚本上报，并转为 PushPlus 管理员运维告警。 */
@Slf4j
@Service
public class QuantResourceAlertNotifyService {

    @Resource
    private PushPlusNotificationConfig pushPlusConfig;
    @Resource
    private QuantOpsNotificationService opsNotificationService;

    public ResponseDTO<String> notifyAdmin(QuantResourceAlertNotifyForm form) {
        verifySecret(form == null ? null : form.getSecret());
        String severity = normalizeSeverity(form.getSeverity());
        String title = StringUtils.defaultIfBlank(form.getTitle(), defaultTitle(severity));
        String content = StringUtils.defaultIfBlank(form.getContent(), buildContent(form, severity));
        String dedupKey = StringUtils.defaultIfBlank(form.getDedupKey(),
                "resource:" + severity + ":" + StringUtils.defaultIfBlank(form.getSourceHost(), "server"));

        boolean sent = opsNotificationService.notifyAdmin("RESOURCE_ALERT", severity, title, content, dedupKey);
        return ResponseDTO.ok(sent ? "资源告警已发送PushPlus管理员通知" : "资源告警已接收，因未启用PushPlus或去重窗口内重复而未发送");
    }

    private void verifySecret(String actual) {
        String expected = StringUtils.trimToEmpty(pushPlusConfig.getOpsAlertSecret());
        byte[] left = expected.getBytes(StandardCharsets.UTF_8);
        byte[] right = StringUtils.trimToEmpty(actual).getBytes(StandardCharsets.UTF_8);
        if (left.length == 0 || !MessageDigest.isEqual(left, right)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "invalid ops alert secret");
        }
    }

    private String normalizeSeverity(String severity) {
        String value = StringUtils.defaultString(severity).toUpperCase();
        if ("CRITICAL".equals(value) || "ERROR".equals(value) || "FAIL".equals(value)) {
            return "CRITICAL";
        }
        return "WARN";
    }

    private String defaultTitle(String severity) {
        return "CRITICAL".equals(severity) ? "衡策量化：服务器资源严重告警" : "衡策量化：服务器资源预警";
    }

    private String buildContent(QuantResourceAlertNotifyForm form, String severity) {
        StringBuilder builder = new StringBuilder();
        builder.append(opsNotificationService.htmlLine("级别", severity));
        builder.append(opsNotificationService.htmlLine("服务器", form == null ? null : form.getSourceHost()));
        builder.append(opsNotificationService.htmlLine("检查时间", form == null ? null : form.getCheckedTime()));
        builder.append("<p><b>告警明细：</b></p>");
        builder.append("<ul>");
        if (form != null && CollectionUtils.isNotEmpty(form.getAlerts())) {
            for (String alert : form.getAlerts()) {
                builder.append("<li>").append(escape(alert)).append("</li>");
            }
        } else {
            builder.append("<li>资源检查脚本发现异常，但未提供明细</li>");
        }
        builder.append("</ul>");
        builder.append("<p><b>建议：</b>登录服务器执行 <code>cd /opt/hengce-quant/deploy && bash scripts/health-check.sh</code>，再按异常服务查看日志或重启。</p>");
        return builder.toString();
    }

    private String escape(String text) {
        return StringUtils.defaultString(text)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}