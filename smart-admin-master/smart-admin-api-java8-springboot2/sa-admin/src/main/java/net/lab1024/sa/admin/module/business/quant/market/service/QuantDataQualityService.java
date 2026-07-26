package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.TickFlowClient;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantDataQualityService {

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;
    @Resource private QuantDataQualityDao dataQualityDao;
    @Resource private QuantDataQualityEvaluator evaluator;
    @Resource private TickFlowClient tickFlowClient;
    @Resource private TickFlowConfig tickFlowConfig;
    private volatile boolean benchmarkCalendarAttempted;
    private volatile String calendarSource = "LOCAL_DAILY_QUOTE";

    public String checkAll() {
        refreshCalendar(true);
        List<QuantSecurityEntity> securities = securityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF")
                .orderByAsc(QuantSecurityEntity::getSecurityId));
        List<java.time.LocalDate> calendar = tradeCalendarDao.selectTradingDates();
        int complete = 0;
        for (QuantSecurityEntity security : securities) {
            QuantDataQualityEntity quality = evaluateAndSave(security, calendar, null);
            if (QuantDataQualityStatus.COMPLETE.equals(quality.getQualityStatus())) complete++;
        }
        return "质量检查完成：共" + securities.size() + "只，完整" + complete + "只，不完整" + (securities.size() - complete) + "只";
    }

    public QuantDataQualityEntity checkSecurity(Long securityId) {
        refreshCalendar(true);
        return evaluateSecurity(securityId);
    }

    public void prepareCalendarForKlineSync() {
        refreshBenchmarkCalendar();
    }

    QuantDataQualityEntity checkSecurityLocal(Long securityId) {
        refreshCalendar(false);
        return evaluateSecurity(securityId);
    }

    private QuantDataQualityEntity evaluateSecurity(Long securityId) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) throw new BusinessException("标的不存在");
        return evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void markSyncFailure(Long securityId, String errorMessage) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) return;
        refreshCalendar(false);
        evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), errorMessage);
    }

    public QuantDataQualityEntity getQuality(Long securityId) {
        return dataQualityDao.selectBySecurity(securityId, "forward");
    }

    public void requireComplete(Long securityId, String operation) {
        QuantDataQualityEntity quality = getQuality(securityId);
        if (quality == null) {
            throw new BusinessException(operation + "前请先在标的中心执行数据质量检查");
        }
        if (!QuantDataQualityStatus.COMPLETE.equals(quality.getQualityStatus())) {
            throw new BusinessException(operation + "已跳过：该标的数据质量为" + statusLabel(quality.getQualityStatus())
                    + "（" + quality.getProblemReason() + "）");
        }
    }

    public String statusLabel(String status) {
        if (QuantDataQualityStatus.COMPLETE.equals(status)) return "完整";
        if (QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)) return "历史不足";
        if (QuantDataQualityStatus.MISSING_LATEST.equals(status)) return "缺少最新数据";
        if (QuantDataQualityStatus.MIDDLE_GAP.equals(status)) return "中间缺口";
        if (QuantDataQualityStatus.PRICE_ANOMALY.equals(status)) return "价格异常";
        if (QuantDataQualityStatus.SYNC_FAILED.equals(status)) return "同步失败";
        return "未检查";
    }

    private QuantDataQualityEntity evaluateAndSave(QuantSecurityEntity security, List<java.time.LocalDate> calendar,
                                                     String syncError) {
        List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, security.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate));
        QuantDataQualityEntity quality = evaluator.evaluate(security, quotes,
                calendar == null ? Collections.emptyList() : calendar,
                QuantKlineSyncConstants.FULL_HISTORY_COUNT, syncError);
        quality.setCalendarSource(calendarSource);
        dataQualityDao.upsert(quality);
        return quality;
    }

    private void refreshCalendar(boolean allowRemote) {
        if (allowRemote) {
            refreshBenchmarkCalendar();
        }
        tradeCalendarDao.importFromLocalQuotes();
    }

    private synchronized void refreshBenchmarkCalendar() {
        if (!benchmarkCalendarAttempted) {
            benchmarkCalendarAttempted = true;
            try {
                List<java.time.LocalDate> dates = tickFlowClient.getDailyKlines(
                                tickFlowConfig.getCalendarBenchmarkSymbol(),
                                Math.max(QuantKlineSyncConstants.FULL_HISTORY_COUNT, tickFlowConfig.getCalendarLookbackCount()),
                                "none").stream()
                        .map(item -> item.getTradeDate()).filter(item -> item != null).distinct().collect(Collectors.toList());
                if (!dates.isEmpty()) {
                    calendarSource = "BENCHMARK_" + tickFlowConfig.getCalendarBenchmarkSymbol();
                    tradeCalendarDao.upsertBenchmarkDates(dates, calendarSource);
                }
            } catch (RuntimeException ex) {
                log.warn("基准指数交易日历同步失败，退回本地行情交易日历: {}", ex.getMessage());
            }
        }
    }
}
