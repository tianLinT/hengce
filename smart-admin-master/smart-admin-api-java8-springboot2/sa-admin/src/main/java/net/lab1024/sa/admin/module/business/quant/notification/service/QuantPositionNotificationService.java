package net.lab1024.sa.admin.module.business.quant.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantIntradayDecisionService;
import net.lab1024.sa.admin.module.business.quant.intraday.service.QuantMarketSession;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity;
import net.lab1024.sa.admin.module.business.quant.notification.client.PushPlusClient;
import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushNotificationDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusRecipientBindingEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.PushPlusNotificationStatusVO;
import net.lab1024.sa.admin.module.business.quant.notification.domain.vo.QuantNotificationScanSummaryVO;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistGroupDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistItemDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 扫描指定用户的现有持仓，并按状态变化推送人工操作参考。 */
@Slf4j
@Service
public class QuantPositionNotificationService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_SENT = "SENT";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final int MAX_WATCHLIST_SCAN_PER_USER = 30;

    @Resource private PushPlusNotificationConfig config;
    @Resource private PushPlusClient pushPlusClient;
    @Resource private QuantPushNotificationDao notificationDao;
    @Resource private QuantPushPlusRecipientBindingService bindingService;
    @Resource private QuantPushNotificationSilenceService silenceService;
    @Resource private QuantPushNotificationPreferenceService preferenceService;
    @Resource private QuantPositionDao quantPositionDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;
    @Resource private QuantWatchlistGroupDao watchlistGroupDao;
    @Resource private QuantWatchlistItemDao watchlistItemDao;
    @Resource private QuantIntradayDecisionService intradayDecisionService;

    public QuantNotificationScanSummaryVO scanConfiguredUsers() {
        return scanBindings(bindingService.listScannableBindings());
    }

    public QuantNotificationScanSummaryVO scanCurrentUser(Long employeeId) {
        QuantPushPlusRecipientBindingEntity binding = bindingService.getScannableByEmployee(employeeId);
        if (binding == null) throw new BusinessException("当前用户尚未绑定并启用PushPlus接收人");
        return scanBindings(Collections.singletonList(binding));
    }

    private QuantNotificationScanSummaryVO scanBindings(List<QuantPushPlusRecipientBindingEntity> bindings) {
        QuantNotificationScanSummaryVO summary = new QuantNotificationScanSummaryVO();
        LocalDateTime now = LocalDateTime.now();
        if (!config.isEnabled()) return skipped(summary, "DISABLED", "PushPlus持仓提醒未启用");
        if (bindings == null || bindings.isEmpty()) return skipped(summary, "NO_USER", "没有已启用且验证成功的PushPlus接收人");
        boolean tradingDay = isTradingDay(now.toLocalDate());
        String marketStatus = QuantMarketSession.resolve(now, tradingDay);
        summary.setMarketStatus(marketStatus);
        if (!QuantMarketSession.isContinuousTrading(marketStatus)) {
            return skipped(summary, marketStatus, "当前不是A股连续竞价时段，不扫描持仓提醒");
        }
        summary.setExecuted(true);
        expireInvalidRetries(now);
        summary.setRetrySentCount(retryDue(now));
        for (QuantPushPlusRecipientBindingEntity binding : bindings) {
            if (binding == null || binding.getEmployeeId() == null) continue;
            Long employeeId = binding.getEmployeeId();
            summary.setEmployeeCount(summary.getEmployeeCount() + 1);
            List<QuantPositionEntity> positions = quantPositionDao.selectList(new LambdaQueryWrapper<QuantPositionEntity>()
                    .eq(QuantPositionEntity::getEmployeeId, employeeId)
                    .eq(QuantPositionEntity::getDeletedFlag, false)
                    .gt(QuantPositionEntity::getQuantity, BigDecimal.ZERO)
                    .orderByAsc(QuantPositionEntity::getPositionId));
            summary.setPositionCount(summary.getPositionCount() + positions.size());
            Set<Long> heldSecurityIds = new HashSet<>();
            for (QuantPositionEntity position : positions) {
                if (position.getSecurityId() != null) heldSecurityIds.add(position.getSecurityId());
                scanPosition(binding, position, summary, now);
            }
            List<Long> watchlistSecurityIds = watchlistSecurityIds(employeeId, heldSecurityIds);
            summary.setWatchlistCount(summary.getWatchlistCount() + watchlistSecurityIds.size());
            for (Long securityId : watchlistSecurityIds) {
                scanWatchlistSecurity(binding, securityId, summary, now);
            }
        }
        summary.setMessage("扫描完成：持仓" + summary.getPositionCount() + "只，自选观察" + summary.getWatchlistCount()
                + "只，可提醒" + summary.getActionableCount() + "只，其中自选" + summary.getWatchlistActionableCount()
                + "只，发送" + summary.getSentCount() + "条，去重" + summary.getDeduplicatedCount()
                + "条，今日静默" + summary.getSilencedCount()
                + "条，类型暂停" + summary.getPreferenceSkippedCount()
                + "条，失败" + summary.getFailedCount() + "条");
        return summary;
    }

    private void scanPosition(QuantPushPlusRecipientBindingEntity binding, QuantPositionEntity position,
            QuantNotificationScanSummaryVO summary, LocalDateTime now) {
        Long employeeId = binding.getEmployeeId();
        try {
            if (silenceService.isSilenced(employeeId, position.getSecurityId(), now.toLocalDate())) {
                summary.setSilencedCount(summary.getSilencedCount() + 1);
                return;
            }
            QuantIntradayDecisionVO decision = intradayDecisionService
                    .analyzeForEmployee(employeeId, position.getSecurityId(), false).getData();
            QuantPositionNotificationPolicy.Event event = QuantPositionNotificationPolicy.classify(decision);
            if (event == null) return;
            if (!preferenceService.isEnabled(employeeId, event.getType())) {
                summary.setPreferenceSkippedCount(summary.getPreferenceSkippedCount() + 1);
                return;
            }
            summary.setActionableCount(summary.getActionableCount() + 1);
            String dedupKey = dedupKey(employeeId, position.getPositionId(), event.getType(), now);
            if (shouldSuppress(employeeId, position, event, dedupKey, now)) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            if (reachedDailyLimit(employeeId, position.getSecurityId(), now.toLocalDate())) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            QuantPushNotificationEntity record = buildRecord(binding, position, decision, event, dedupKey, now);
            try {
                notificationDao.insert(record);
            } catch (DuplicateKeyException duplicate) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            if (sendRecord(record, now)) summary.setSentCount(summary.getSentCount() + 1);
            else summary.setFailedCount(summary.getFailedCount() + 1);
        } catch (RuntimeException exception) {
            summary.setFailedCount(summary.getFailedCount() + 1);
            log.warn("持仓提醒扫描失败，employeeId={}，positionId={}：{}",
                    employeeId, position.getPositionId(), exception.getMessage());
        }
    }


    private void scanWatchlistSecurity(QuantPushPlusRecipientBindingEntity binding, Long securityId,
            QuantNotificationScanSummaryVO summary, LocalDateTime now) {
        Long employeeId = binding.getEmployeeId();
        try {
            if (silenceService.isSilenced(employeeId, securityId, now.toLocalDate())) {
                summary.setSilencedCount(summary.getSilencedCount() + 1);
                return;
            }
            QuantIntradayDecisionVO decision = intradayDecisionService
                    .analyzeForEmployee(employeeId, securityId, false).getData();
            QuantPositionNotificationPolicy.Event event = QuantPositionNotificationPolicy.classifyWatchlist(decision);
            if (event == null) return;
            if (!preferenceService.isEnabled(employeeId, event.getType())) {
                summary.setPreferenceSkippedCount(summary.getPreferenceSkippedCount() + 1);
                return;
            }
            summary.setActionableCount(summary.getActionableCount() + 1);
            summary.setWatchlistActionableCount(summary.getWatchlistActionableCount() + 1);
            String dedupKey = watchlistDedupKey(employeeId, securityId, event.getType(), now);
            if (shouldSuppressWatchlist(employeeId, securityId, event, dedupKey, now)) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            if (reachedDailyLimit(employeeId, securityId, now.toLocalDate())) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            QuantPushNotificationEntity record = buildWatchlistRecord(binding, decision, event, dedupKey, now);
            try {
                notificationDao.insert(record);
            } catch (DuplicateKeyException duplicate) {
                summary.setDeduplicatedCount(summary.getDeduplicatedCount() + 1);
                return;
            }
            if (sendRecord(record, now)) summary.setSentCount(summary.getSentCount() + 1);
            else summary.setFailedCount(summary.getFailedCount() + 1);
        } catch (RuntimeException exception) {
            summary.setFailedCount(summary.getFailedCount() + 1);
            log.warn("自选提醒扫描失败，employeeId={}，securityId={}：{}",
                    employeeId, securityId, exception.getMessage());
        }
    }

    private List<Long> watchlistSecurityIds(Long employeeId, Set<Long> excludedSecurityIds) {
        List<QuantWatchlistGroupEntity> groups = watchlistGroupDao.selectList(new LambdaQueryWrapper<QuantWatchlistGroupEntity>()
                .eq(QuantWatchlistGroupEntity::getEmployeeId, employeeId)
                .eq(QuantWatchlistGroupEntity::getDeletedFlag, false)
                .orderByAsc(QuantWatchlistGroupEntity::getSort)
                .orderByAsc(QuantWatchlistGroupEntity::getGroupId));
        if (groups == null || groups.isEmpty()) return Collections.emptyList();
        List<Long> groupIds = new ArrayList<>();
        for (QuantWatchlistGroupEntity group : groups) if (group.getGroupId() != null) groupIds.add(group.getGroupId());
        if (groupIds.isEmpty()) return Collections.emptyList();
        List<QuantWatchlistItemEntity> items = watchlistItemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                .in(QuantWatchlistItemEntity::getGroupId, groupIds)
                .orderByAsc(QuantWatchlistItemEntity::getSort)
                .orderByAsc(QuantWatchlistItemEntity::getItemId));
        if (items == null || items.isEmpty()) return Collections.emptyList();
        Set<Long> result = new LinkedHashSet<>();
        Set<Long> excluded = excludedSecurityIds == null ? Collections.emptySet() : excludedSecurityIds;
        for (QuantWatchlistItemEntity item : items) {
            Long securityId = item.getSecurityId();
            if (securityId == null || excluded.contains(securityId)) continue;
            result.add(securityId);
            if (result.size() >= MAX_WATCHLIST_SCAN_PER_USER) break;
        }
        return new ArrayList<>(result);
    }

    private boolean shouldSuppress(Long employeeId, QuantPositionEntity position,
            QuantPositionNotificationPolicy.Event event, String dedupKey, LocalDateTime now) {
        Long sameWindow = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getDedupKey, dedupKey));
        if (sameWindow != null && sameWindow > 0) return true;
        QuantPushNotificationEntity latest = notificationDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationEntity::getPositionId, position.getPositionId())
                .eq(QuantPushNotificationEntity::getSignalAction, event.getType())
                .ge(QuantPushNotificationEntity::getCreateTime, now.toLocalDate().atStartOfDay())
                .lt(QuantPushNotificationEntity::getCreateTime, now.toLocalDate().plusDays(1).atStartOfDay())
                .in(QuantPushNotificationEntity::getStatus, STATUS_PENDING, STATUS_SENT, STATUS_FAILED)
                .orderByDesc(QuantPushNotificationEntity::getNotificationId).last("LIMIT 1"));
        if (latest == null) return false;
        return QuantPositionNotificationPolicy.suppressDailyRepeat(
                latest.getSignalAction(), latest.getStatus(), latest.getSeverity(),
                event.getType(), event.getSeverity());
    }


    private boolean shouldSuppressWatchlist(Long employeeId, Long securityId,
            QuantPositionNotificationPolicy.Event event, String dedupKey, LocalDateTime now) {
        Long sameWindow = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getDedupKey, dedupKey));
        if (sameWindow != null && sameWindow > 0) return true;
        QuantPushNotificationEntity latest = notificationDao.selectOne(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationEntity::getSecurityId, securityId)
                .isNull(QuantPushNotificationEntity::getPositionId)
                .eq(QuantPushNotificationEntity::getSignalAction, event.getType())
                .ge(QuantPushNotificationEntity::getCreateTime, now.toLocalDate().atStartOfDay())
                .lt(QuantPushNotificationEntity::getCreateTime, now.toLocalDate().plusDays(1).atStartOfDay())
                .in(QuantPushNotificationEntity::getStatus, STATUS_PENDING, STATUS_SENT, STATUS_FAILED)
                .orderByDesc(QuantPushNotificationEntity::getNotificationId).last("LIMIT 1"));
        if (latest == null) return false;
        return QuantPositionNotificationPolicy.suppressDailyRepeat(
                latest.getSignalAction(), latest.getStatus(), latest.getSeverity(),
                event.getType(), event.getSeverity());
    }

    private boolean reachedDailyLimit(Long employeeId, Long securityId, LocalDate day) {
        LocalDateTime start = day.atStartOfDay();
        LocalDateTime end = day.plusDays(1).atStartOfDay();
        Long userCount = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .ge(QuantPushNotificationEntity::getCreateTime, start)
                .lt(QuantPushNotificationEntity::getCreateTime, end)
                .in(QuantPushNotificationEntity::getStatus, STATUS_PENDING, STATUS_SENT, STATUS_FAILED));
        if (userCount != null && userCount >= Math.max(1, config.getMaxPerUserPerDay())) return true;
        Long securityCount = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationEntity::getSecurityId, securityId)
                .ge(QuantPushNotificationEntity::getCreateTime, start)
                .lt(QuantPushNotificationEntity::getCreateTime, end)
                .in(QuantPushNotificationEntity::getStatus, STATUS_PENDING, STATUS_SENT, STATUS_FAILED));
        return securityCount != null && securityCount >= Math.max(1, config.getMaxPerSecurityPerDay());
    }

    private QuantPushNotificationEntity buildRecord(QuantPushPlusRecipientBindingEntity binding,
            QuantPositionEntity position, QuantIntradayDecisionVO decision,
            QuantPositionNotificationPolicy.Event event, String dedupKey, LocalDateTime now) {
        QuantPushNotificationEntity entity = new QuantPushNotificationEntity();
        entity.setRecipientBindingId(binding.getBindingId());
        entity.setRecipientType(binding.getRecipientType());
        entity.setRecipientMask(bindingService.recipientMask(binding));
        entity.setEmployeeId(binding.getEmployeeId()); entity.setPositionId(position.getPositionId());
        entity.setSecurityId(position.getSecurityId()); entity.setDecisionId(decision.getDecisionId());
        entity.setEventType(event.getType()); entity.setSeverity(event.getSeverity()); entity.setDedupKey(dedupKey);
        entity.setSignalAction(event.getType());
        entity.setSignalLabel(QuantPositionNotificationPolicy.displayLabel(event, decision));
        entity.setCurrentPrice(decision.getCurrentPrice()); entity.setHeldQuantity(decision.getHeldQuantity());
        entity.setAvailableQuantity(decision.getAvailableQuantity());
        entity.setRecommendedQuantity(decision.getRecommendedTradeQuantity());
        entity.setRecommendedAmount(decision.getRecommendedTradeAmount());
        entity.setTitle(buildTitle(decision, event, "现有持仓")); entity.setContent(buildContent(decision, event, "现有持仓"));
        entity.setChannelProfile(QuantPushPlusRecipientBindingService.TYPE_FRIEND.equals(binding.getRecipientType())
                ? "MEMBER" : config.primaryProfile());
        entity.setStatus(STATUS_PENDING); entity.setAttemptCount(0);
        entity.setValidUntil(decision.getValidUntil()); entity.setCreateTime(now); entity.setUpdateTime(now);
        return entity;
    }


    private QuantPushNotificationEntity buildWatchlistRecord(QuantPushPlusRecipientBindingEntity binding,
            QuantIntradayDecisionVO decision, QuantPositionNotificationPolicy.Event event,
            String dedupKey, LocalDateTime now) {
        QuantPushNotificationEntity entity = new QuantPushNotificationEntity();
        entity.setRecipientBindingId(binding.getBindingId());
        entity.setRecipientType(binding.getRecipientType());
        entity.setRecipientMask(bindingService.recipientMask(binding));
        entity.setEmployeeId(binding.getEmployeeId()); entity.setPositionId(null);
        entity.setSecurityId(decision.getSecurityId()); entity.setDecisionId(decision.getDecisionId());
        entity.setEventType(event.getType()); entity.setSeverity(event.getSeverity()); entity.setDedupKey(dedupKey);
        entity.setSignalAction(event.getType());
        entity.setSignalLabel(event.getLabel());
        entity.setCurrentPrice(decision.getCurrentPrice()); entity.setHeldQuantity(decision.getHeldQuantity());
        entity.setAvailableQuantity(decision.getAvailableQuantity());
        entity.setRecommendedQuantity(decision.getRecommendedTradeQuantity());
        entity.setRecommendedAmount(decision.getRecommendedTradeAmount());
        entity.setTitle(buildTitle(decision, event, "自选观察（未持仓）")); entity.setContent(buildContent(decision, event, "自选观察（未持仓）"));
        entity.setChannelProfile(QuantPushPlusRecipientBindingService.TYPE_FRIEND.equals(binding.getRecipientType())
                ? "MEMBER" : config.primaryProfile());
        entity.setStatus(STATUS_PENDING); entity.setAttemptCount(0);
        entity.setValidUntil(decision.getValidUntil()); entity.setCreateTime(now); entity.setUpdateTime(now);
        return entity;
    }

    private boolean sendRecord(QuantPushNotificationEntity record, LocalDateTime now) {
        if (record.getValidUntil() != null && record.getValidUntil().isBefore(now)) {
            record.setStatus(STATUS_EXPIRED); record.setNextRetryTime(null); record.setUpdateTime(now);
            notificationDao.updateById(record); return false;
        }
        QuantPushPlusRecipientBindingEntity binding = bindingService
                .getScannableById(record.getRecipientBindingId(), record.getEmployeeId());
        if (binding == null) {
            record.setStatus(STATUS_EXPIRED); record.setNextRetryTime(null);
            record.setProviderCode("RECIPIENT_DISABLED");
            record.setProviderMessage("接收人已停用、删除或尚未验证，任务不再重试");
            record.setUpdateTime(now); notificationDao.updateById(record); return false;
        }
        boolean friend = QuantPushPlusRecipientBindingService.TYPE_FRIEND.equals(binding.getRecipientType());
        String profile = friend ? "MEMBER" : StringUtils.defaultIfBlank(record.getChannelProfile(), config.primaryProfile());
        if (profileLimitReached(profile, now.toLocalDate())) {
            if (!friend && "MEMBER".equals(profile) && config.isFreeFallbackEnabled()
                    && config.hasDistinctFreeToken() && !profileLimitReached("FREE", now.toLocalDate())) profile = "FREE";
            else return markFailed(record, profile, "LOCAL_DAILY_LIMIT", "本地通道日限额已达到", now);
        }
        String to = friend ? binding.getFriendToken() : null;
        PushPlusClient.SendResult result = pushPlusClient.send(profile, to, record.getTitle(), record.getContent());
        if (!friend && !result.isSuccess() && !result.isDeliveryUncertain() && "MEMBER".equals(profile)
                && config.isFreeFallbackEnabled() && config.hasDistinctFreeToken()
                && !profileLimitReached("FREE", now.toLocalDate())) {
            result = pushPlusClient.send("FREE", null, record.getTitle(), record.getContent());
        }
        record.setAttemptCount(value(record.getAttemptCount()) + 1);
        record.setChannelProfile(result.getProfile());
        record.setRecipientMask(bindingService.recipientMask(binding));
        record.setProviderCode(truncate(result.getProviderCode(), 32));
        record.setProviderMessage(truncate(result.getProviderMessage(), 500));
        record.setUpdateTime(now);
        if (result.isSuccess()) {
            record.setStatus(STATUS_SENT); record.setSentTime(now); record.setNextRetryTime(null);
            notificationDao.updateById(record); return true;
        }
        record.setStatus(STATUS_FAILED);
        boolean retryable = result.isRetryable() && !result.isDeliveryUncertain();
        if (result.isDeliveryUncertain()) {
            record.setProviderMessage(truncate(result.getProviderMessage() + "；请求结果未知，为避免重复通知不自动重试", 500));
        } else if (!result.isRetryable()) {
            record.setProviderMessage(truncate(result.getProviderMessage() + "；参数/配置类错误不自动重试", 500));
        }
        record.setNextRetryTime(retryable && record.getAttemptCount() < Math.max(1, config.getMaxAttempts())
                ? now.plusMinutes(Math.max(1, config.getRetryDelayMinutes())) : null);
        notificationDao.updateById(record);
        return false;
    }

    private boolean markFailed(QuantPushNotificationEntity record, String profile,
            String code, String message, LocalDateTime now) {
        record.setAttemptCount(value(record.getAttemptCount()) + 1); record.setChannelProfile(profile);
        record.setProviderCode(code); record.setProviderMessage(message + "；本地限制/配置类失败不自动重试"); record.setStatus(STATUS_FAILED);
        record.setNextRetryTime(null);
        record.setUpdateTime(now); notificationDao.updateById(record); return false;
    }

    private int retryDue(LocalDateTime now) {
        List<QuantPushNotificationEntity> records = notificationDao.selectList(
                new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getStatus, STATUS_FAILED)
                .isNotNull(QuantPushNotificationEntity::getRecipientBindingId)
                .isNotNull(QuantPushNotificationEntity::getNextRetryTime)
                .le(QuantPushNotificationEntity::getNextRetryTime, now)
                .lt(QuantPushNotificationEntity::getAttemptCount, Math.max(1, config.getMaxAttempts()))
                .orderByAsc(QuantPushNotificationEntity::getNextRetryTime).last("LIMIT 50"));
        int sent = 0;
        for (QuantPushNotificationEntity record : records) if (sendRecord(record, now)) sent++;
        return sent;
    }

    private void expireInvalidRetries(LocalDateTime now) {
        List<QuantPushNotificationEntity> expired = notificationDao.selectList(
                new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getStatus, STATUS_FAILED)
                .isNotNull(QuantPushNotificationEntity::getValidUntil)
                .lt(QuantPushNotificationEntity::getValidUntil, now).last("LIMIT 200"));
        for (QuantPushNotificationEntity record : expired) {
            record.setStatus(STATUS_EXPIRED); record.setNextRetryTime(null); record.setUpdateTime(now);
            notificationDao.updateById(record);
        }
    }

    private boolean profileLimitReached(String profile, LocalDate day) {
        Long count = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getChannelProfile, profile)
                .eq(QuantPushNotificationEntity::getStatus, STATUS_SENT)
                .ge(QuantPushNotificationEntity::getSentTime, day.atStartOfDay())
                .lt(QuantPushNotificationEntity::getSentTime, day.plusDays(1).atStartOfDay()));
        int limit = "FREE".equals(profile) ? config.getFreeDailyLimit() : config.getMemberDailyLimit();
        return count != null && count >= Math.max(1, limit);
    }

    public PushPlusClient.SendResult sendTest(Long employeeId, String requestedProfile) {
        QuantPushPlusRecipientBindingEntity binding = bindingService.getByEmployee(employeeId);
        if (binding == null) throw new BusinessException("当前用户尚未配置PushPlus接收人");
        return bindingService.test(binding.getBindingId(), requestedProfile);
    }

    public List<QuantPushNotificationEntity> history(Long employeeId, int limit) {
        return notificationDao.selectList(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantPushNotificationEntity::getNotificationId)
                .last("LIMIT " + Math.max(1, Math.min(200, limit))));
    }

    public PushPlusNotificationStatusVO status(Long employeeId) {
        PushPlusNotificationStatusVO result = new PushPlusNotificationStatusVO();
        result.setEnabled(config.isEnabled()); result.setMode(config.getMode());
        result.setMemberConfigured(StringUtils.isNotBlank(config.getMemberToken()));
        result.setFreeConfigured(StringUtils.isNotBlank(config.getFreeToken()));
        result.setSameTokenFreeFallback(StringUtils.isNotBlank(config.getMemberToken()) && StringUtils.isBlank(config.getFreeToken()));
        QuantPushPlusRecipientBindingEntity binding = bindingService.getByEmployee(employeeId);
        result.setRecipientBound(binding != null);
        if (binding != null) {
            result.setRecipientType(binding.getRecipientType());
            result.setRecipientEnabled(Boolean.TRUE.equals(binding.getEnabledFlag()));
            result.setRecipientVerified(Boolean.TRUE.equals(binding.getVerifiedFlag()));
        }
        result.setDuplicateWindowMinutes(config.getDuplicateWindowMinutes());
        result.setMaxPerUserPerDay(config.getMaxPerUserPerDay());
        LocalDate day = LocalDate.now();
        Long sent = notificationDao.selectCount(new LambdaQueryWrapper<QuantPushNotificationEntity>()
                .eq(QuantPushNotificationEntity::getEmployeeId, employeeId)
                .eq(QuantPushNotificationEntity::getStatus, STATUS_SENT)
                .ge(QuantPushNotificationEntity::getSentTime, day.atStartOfDay())
                .lt(QuantPushNotificationEntity::getSentTime, day.plusDays(1).atStartOfDay()));
        result.setCurrentUserSentToday(sent == null ? 0 : sent.intValue());
        return result;
    }

    private boolean isTradingDay(LocalDate date) {
        Long count = tradeCalendarDao.selectCount(new LambdaQueryWrapper<QuantTradeCalendarEntity>()
                .eq(QuantTradeCalendarEntity::getMarket, "CN")
                .eq(QuantTradeCalendarEntity::getTradeDate, date)
                .eq(QuantTradeCalendarEntity::getTradingDayFlag, true));
        if (count != null && count > 0) return true;
        // 盘中当日可能尚未进入历史交易日历；工作日先扫描，再由实时行情日期和新鲜度最终拦截。
        DayOfWeek dayOfWeek = date.getDayOfWeek();
        return dayOfWeek != DayOfWeek.SATURDAY && dayOfWeek != DayOfWeek.SUNDAY;
    }

    private QuantNotificationScanSummaryVO skipped(QuantNotificationScanSummaryVO summary,
            String marketStatus, String message) {
        summary.setExecuted(false); summary.setMarketStatus(marketStatus); summary.setMessage(message); return summary;
    }

    private String dedupKey(Long employeeId, Long positionId, String action, LocalDateTime now) {
        int window = Math.max(1, config.getDuplicateWindowMinutes());
        long minute = now.atZone(ZoneId.systemDefault()).toEpochSecond() / 60;
        return employeeId + ":" + positionId + ":" + now.toLocalDate().toString().replace("-", "")
                + ":" + action + ":" + minute / window;
    }


    private String watchlistDedupKey(Long employeeId, Long securityId, String action, LocalDateTime now) {
        int window = Math.max(1, config.getDuplicateWindowMinutes());
        long minute = now.atZone(ZoneId.systemDefault()).toEpochSecond() / 60;
        return employeeId + ":W:" + securityId + ":" + now.toLocalDate().toString().replace("-", "")
                + ":" + action + ":" + minute / window;
    }

    private String buildTitle(QuantIntradayDecisionVO decision, QuantPositionNotificationPolicy.Event event, String scopeLabel) {
        String name = StringUtils.defaultIfBlank(decision.getSecurityName(), "未知标的");
        String symbol = StringUtils.defaultIfBlank(decision.getSymbol(), "--");
        return "【" + notificationCategory(event, scopeLabel) + "·" + actionShortLabel(event)
                + "】" + name + " " + symbol;
    }

    private String buildContent(QuantIntradayDecisionVO decision, QuantPositionNotificationPolicy.Event event, String scopeLabel) {
        String action = QuantPositionNotificationPolicy.displayLabel(event, decision);
        String risk = severityLabel(event.getSeverity());
        String color = severityColor(event.getSeverity());
        StringBuilder html = new StringBuilder(1500);
        html.append("<div style='border-left:4px solid ").append(color)
                .append(";padding:8px 12px;background:#f7f8fa'>")
                .append("<h2 style='margin:0 0 6px;color:").append(color).append("'>")
                .append(escape(action)).append("</h2>")
                .append("<p style='margin:0'><b>").append(escape(risk)).append("</b> · ")
                .append(escape(decision.getSecurityName())).append(" ")
                .append(escape(decision.getSymbol())).append("</p></div>");
        row(html, "提醒类型", notificationCategory(event, scopeLabel));
        row(html, "提醒范围", StringUtils.defaultIfBlank(scopeLabel, "现有持仓"));
        row(html, "操作建议", action);
        row(html, "风险等级", risk);
        row(html, "当前价格", number(decision.getCurrentPrice()));
        row(html, "建议交易", tradeSummary(decision));
        row(html, "当前/可卖", number(decision.getHeldQuantity()) + " / " + number(decision.getAvailableQuantity()));
        row(html, "决策时间", decision.getDecisionTime() == null ? "--" : TIME_FORMAT.format(decision.getDecisionTime()));
        row(html, "日线/盘中评分", score(decision.getDailyScore()) + " / " + score(decision.getIntradayScore()));
        row(html, "执行状态", decision.isExecutable() ? "行情条件允许，可人工核对" : "当前不可执行，请勿操作");
        if (StringUtils.isNotBlank(decision.getBlockReason())) row(html, "限制原因", decision.getBlockReason());
        appendList(html, "主要依据", decision.getReasons());
        appendList(html, "风险提示", decision.getRisks());
        if (StringUtils.isNotBlank(decision.getExecutionNote())) row(html, "执行说明", decision.getExecutionNote());
        html.append("<p style='padding:8px 10px;background:#f2f4f7'><b>减少重复提醒：</b>")
                .append("打开衡策量化小程序 → 更多 → 持仓提醒，可将本标的静默至今日结束。</p>");
        html.append("<hr/><p><b>仅供研究和人工决策参考，不构成投资建议，不会自动下单。</b></p>");
        return html.toString();
    }


    private String notificationCategory(QuantPositionNotificationPolicy.Event event, String scopeLabel) {
        String type = event == null ? null : event.getType();
        if ("STOP_LOSS".equals(type) || "SELL_EXIT".equals(type) || "REDUCE_POSITION".equals(type)) return "风险预警";
        if (StringUtils.contains(scopeLabel, "自选")) return "自选观察";
        return "持仓观察";
    }
    private String actionShortLabel(QuantPositionNotificationPolicy.Event event) {
        String type = event.getType();
        if ("BUY_PROBE".equals(type)) return "试探加仓";
        if ("ADD_POSITION".equals(type)) return "加仓";
        if ("REDUCE_POSITION".equals(type)) return "减仓";
        if ("SELL_EXIT".equals(type)) return "退出";
        if ("STOP_LOSS".equals(type)) return "止损";
        return StringUtils.defaultIfBlank(event.getLabel(), "持仓提醒").replace("提醒", "").replace("风险预警", "预警");
    }

    private String severityLabel(String severity) {
        if ("CRITICAL".equals(severity)) return "紧急风险";
        if ("HIGH".equals(severity)) return "高风险";
        if ("MEDIUM".equals(severity)) return "中风险";
        if ("NOTICE".equals(severity)) return "关注";
        return StringUtils.defaultIfBlank(severity, "提醒");
    }

    private String severityColor(String severity) {
        if ("CRITICAL".equals(severity) || "HIGH".equals(severity)) return "#b42318";
        if ("MEDIUM".equals(severity)) return "#b54708";
        return "#175cd3";
    }

    private String tradeSummary(QuantIntradayDecisionVO decision) {
        String quantity = number(decision.getRecommendedTradeQuantity());
        String amount = number(decision.getRecommendedTradeAmount());
        if ("--".equals(quantity) && "--".equals(amount)) return "以盘中决策页面为准";
        if ("--".equals(amount)) return "数量 " + quantity;
        if ("--".equals(quantity)) return "参考金额约 " + amount + " 元";
        return "数量 " + quantity + "，参考金额约 " + amount + " 元";
    }

    private void row(StringBuilder html, String label, String value) {
        html.append("<p><b>").append(escape(label)).append("：</b>").append(escape(value)).append("</p>");
    }

    private void appendList(StringBuilder html, String title, List<String> source) {
        if (source == null || source.isEmpty()) return;
        html.append("<p><b>").append(escape(title)).append("：</b></p><ul>");
        int count = 0;
        for (String item : source) {
            if (StringUtils.isBlank(item)) continue;
            html.append("<li>").append(escape(item)).append("</li>");
            if (++count >= 3) break;
        }
        html.append("</ul>");
    }

    private String escape(String value) {
        return StringUtils.defaultString(value).replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String number(BigDecimal value) {
        return value == null ? "--" : value.setScale(Math.min(4, Math.max(0, value.scale())), RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    private String score(Integer value) { return value == null ? "--" : String.valueOf(value); }
    private int value(Integer value) { return value == null ? 0 : value; }
    private String truncate(String value, int length) {
        if (value == null) return null;
        return value.length() <= length ? value : value.substring(0, length);
    }
}
