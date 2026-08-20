package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusBindingVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantPushPlusOpsOverviewVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 面向管理员的 PushPlus 推送运营统计。 */
@Service
public class QuantPushPlusOpsOverviewService {

    private static final int MAX_RECORD_LIMIT = 1000;

    @Resource private QuantPushNotificationDao notificationDao;
    @Resource private QuantPushPlusRecipientBindingService bindingService;
    @Resource private PushPlusNotificationConfig config;

    public QuantPushPlusOpsOverviewVO overview(Long currentEmployeeId, int hours) {
        if (!config.isOwnerEmployee(currentEmployeeId)) throw new BusinessException("仅 PushPlus 管理员可查看运营概览");
        int windowHours = Math.max(1, Math.min(hours, 168));
        LocalDateTime since = LocalDateTime.now().minusHours(windowHours);
        List<QuantPushPlusBindingVO> bindings = bindingService.listBindings();
        List<QuantPushNotificationEntity> records = notificationDao.selectList(
                new LambdaQueryWrapper<QuantPushNotificationEntity>()
                        .ge(QuantPushNotificationEntity::getCreateTime, since)
                        .orderByDesc(QuantPushNotificationEntity::getNotificationId)
                        .last("LIMIT " + MAX_RECORD_LIMIT));

        QuantPushPlusOpsOverviewVO vo = new QuantPushPlusOpsOverviewVO();
        vo.setWindowHours(windowHours);
        vo.setBindings(bindings);
        fillBindingSummary(vo, bindings);
        fillNotificationSummary(vo, records);
        vo.setFailureReasons(topFailureReasons(records, 5));
        return vo;
    }

    private void fillBindingSummary(QuantPushPlusOpsOverviewVO vo, List<QuantPushPlusBindingVO> bindings) {
        int enabled = 0;
        int verified = 0;
        for (QuantPushPlusBindingVO binding : bindings) {
            if (Boolean.TRUE.equals(binding.getEnabledFlag())) enabled++;
            if (Boolean.TRUE.equals(binding.getVerifiedFlag())) verified++;
        }
        vo.setBindingCount(bindings.size());
        vo.setEnabledBindingCount(enabled);
        vo.setVerifiedBindingCount(verified);
    }

    private void fillNotificationSummary(QuantPushPlusOpsOverviewVO vo, List<QuantPushNotificationEntity> records) {
        int sent = 0;
        int failed = 0;
        int pending = 0;
        int expired = 0;
        int pendingRetry = 0;
        for (QuantPushNotificationEntity record : records) {
            String status = StringUtils.defaultString(record.getStatus());
            if ("SENT".equals(status)) sent++;
            else if ("FAILED".equals(status)) {
                failed++;
                if (record.getNextRetryTime() != null) pendingRetry++;
            } else if ("PENDING".equals(status)) pending++;
            else if ("EXPIRED".equals(status)) expired++;
        }
        vo.setTotalCount(records.size());
        vo.setSentCount(sent);
        vo.setFailedCount(failed);
        vo.setPendingCount(pending);
        vo.setExpiredCount(expired);
        vo.setPendingRetryCount(pendingRetry);
        int denominator = sent + failed;
        vo.setSuccessRatePct(denominator == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(sent).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP));
    }

    private List<QuantPushPlusOpsOverviewVO.FailureReasonVO> topFailureReasons(
            List<QuantPushNotificationEntity> records, int limit) {
        Map<String, QuantPushPlusOpsOverviewVO.FailureReasonVO> reasonMap = new HashMap<>();
        for (QuantPushNotificationEntity record : records) {
            if (!"FAILED".equals(record.getStatus())) continue;
            String providerCode = StringUtils.defaultIfBlank(record.getProviderCode(), "UNKNOWN");
            String providerMessage = StringUtils.defaultIfBlank(record.getProviderMessage(), "未返回失败原因");
            String reason = normalizeReason(providerCode, providerMessage);
            QuantPushPlusOpsOverviewVO.FailureReasonVO item = reasonMap.get(reason);
            if (item == null) {
                item = new QuantPushPlusOpsOverviewVO.FailureReasonVO();
                item.setReason(reason);
                item.setProviderCode(providerCode);
                item.setProviderMessage(truncate(providerMessage, 160));
                item.setCount(0);
                reasonMap.put(reason, item);
            }
            item.setCount(item.getCount() + 1);
            LocalDateTime recordTime = record.getSentTime() == null ? record.getCreateTime() : record.getSentTime();
            if (item.getLatestTime() == null || (recordTime != null && recordTime.isAfter(item.getLatestTime()))) {
                item.setLatestTime(recordTime);
                item.setLatestTitle(record.getTitle());
            }
        }
        List<QuantPushPlusOpsOverviewVO.FailureReasonVO> list = new ArrayList<>(reasonMap.values());
        list.sort((left, right) -> {
            int countCompare = right.getCount().compareTo(left.getCount());
            if (countCompare != 0) return countCompare;
            LocalDateTime leftTime = left.getLatestTime();
            LocalDateTime rightTime = right.getLatestTime();
            if (leftTime == null && rightTime == null) return 0;
            if (leftTime == null) return 1;
            if (rightTime == null) return -1;
            return rightTime.compareTo(leftTime);
        });
        return list.size() <= limit ? list : new ArrayList<>(list.subList(0, limit));
    }

    private String normalizeReason(String providerCode, String providerMessage) {
        String message = providerMessage.toLowerCase();
        if (message.contains("token")) return "Token / 接收人配置异常";
        if (message.contains("限流") || message.contains("频率") || message.contains("too many") || message.contains("429")) {
            return "PushPlus 限流或频率过高";
        }
        if (message.contains("timeout") || message.contains("超时")) return "请求超时";
        if (message.contains("未绑定") || message.contains("停用") || message.contains("好友")) return "接收人未绑定或停用";
        return providerCode + " · " + truncate(providerMessage, 40);
    }

    private String truncate(String value, int length) {
        if (value == null) return null;
        return value.length() <= length ? value : value.substring(0, length);
    }
}
