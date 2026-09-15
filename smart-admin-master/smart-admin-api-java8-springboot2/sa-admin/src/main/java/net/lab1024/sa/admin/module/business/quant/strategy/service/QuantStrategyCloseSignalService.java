package net.lab1024.sa.admin.module.business.quant.strategy.service;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.module.business.quant.signal.dao.QuantSignalDao;
import net.lab1024.sa.admin.module.business.quant.signal.domain.entity.QuantSignalEntity;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyBindingDao;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyDao;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyBindingEntity;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistGroupDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.dao.QuantWatchlistItemDao;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

/** 为用户已经启用的自定义策略生成幂等收盘研究信号，不改变策略状态。 */
@Slf4j
@Service
public class QuantStrategyCloseSignalService {

    @Resource private QuantStrategyDao strategyDao;
    @Resource private QuantStrategyBindingDao bindingDao;
    @Resource private QuantWatchlistGroupDao groupDao;
    @Resource private QuantWatchlistItemDao itemDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantSignalDao signalDao;
    @Resource private QuantRiskGateService riskGateService;
    @Resource private QuantStrategyCloseSignalEngine signalEngine;

    public Summary generate(LocalDate tradeDate) {
        Summary summary = new Summary();
        List<QuantStrategyEntity> strategies = strategyDao.selectList(new LambdaQueryWrapper<QuantStrategyEntity>()
                .eq(QuantStrategyEntity::getEnabledFlag, true)
                .eq(QuantStrategyEntity::getDeletedFlag, false)
                .orderByAsc(QuantStrategyEntity::getStrategyId));
        if (strategies == null) strategies = Collections.emptyList();
        summary.setStrategyCount(strategies.size());
        for (QuantStrategyEntity strategy : strategies) generateStrategy(strategy, tradeDate, summary);
        summary.setMessage("收盘策略信号：启用策略" + summary.strategyCount + "个，扫描标的" + summary.securityCount
                + "只，生成或更新" + summary.signalCount + "条，买入门禁拦截" + summary.blockedCount
                + "条，数据不足" + summary.skippedCount + "条，失败" + summary.failedCount + "条");
        return summary;
    }

    private void generateStrategy(QuantStrategyEntity strategy, LocalDate tradeDate, Summary summary) {
        try {
            if (strategy == null || strategy.getStrategyId() == null || strategy.getEmployeeId() == null) {
                summary.failedCount++;
                return;
            }
            QuantStrategyBindingEntity binding = bindingDao.selectOne(new LambdaQueryWrapper<QuantStrategyBindingEntity>()
                    .eq(QuantStrategyBindingEntity::getStrategyId, strategy.getStrategyId())
                    .eq(QuantStrategyBindingEntity::getBindingType, "WATCHLIST_GROUP").last("LIMIT 1"));
            if (binding == null || !ownedGroup(binding.getTargetId(), strategy.getEmployeeId())) {
                summary.failedCount++;
                return;
            }
            List<QuantWatchlistItemEntity> items = itemDao.selectList(new LambdaQueryWrapper<QuantWatchlistItemEntity>()
                    .eq(QuantWatchlistItemEntity::getGroupId, binding.getTargetId())
                    .orderByAsc(QuantWatchlistItemEntity::getSort)
                    .orderByAsc(QuantWatchlistItemEntity::getItemId));
            if (items == null) items = Collections.emptyList();
            boolean buyAllowed = buyAllowed(strategy);
            int historyCount = historyCount(strategy.getRuleJson());
            for (QuantWatchlistItemEntity item : items) {
                summary.securityCount++;
                generateSecurity(strategy, item, tradeDate, historyCount, buyAllowed, summary);
            }
        } catch (RuntimeException exception) {
            summary.failedCount++;
            log.warn("generate close signals failed, strategyId={}: {}",
                    strategy == null ? null : strategy.getStrategyId(), exception.getMessage());
        }
    }

    private void generateSecurity(QuantStrategyEntity strategy, QuantWatchlistItemEntity item, LocalDate tradeDate,
            int historyCount, boolean buyAllowed, Summary summary) {
        try {
            if (item == null || item.getSecurityId() == null) {
                summary.skippedCount++;
                return;
            }
            List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectRecentKlinesThroughDate(
                    item.getSecurityId(), "forward", tradeDate, historyCount);
            QuantStrategyCloseSignalEngine.Result result = signalEngine.evaluate(strategy.getRuleJson(), tradeDate, quotes);
            if (result == null) {
                summary.skippedCount++;
                return;
            }
            if (isBuySignal(result.getSignalType()) && !buyAllowed) {
                summary.blockedCount++;
                return;
            }
            QuantSignalEntity signal = new QuantSignalEntity();
            signal.setStrategyId(strategy.getStrategyId());
            signal.setSecurityId(item.getSecurityId());
            signal.setTradeDate(tradeDate);
            signal.setSignalStage("CLOSE");
            signal.setSignalType(result.getSignalType());
            signal.setTriggerPrice(result.getTriggerPrice());
            signal.setMa26(result.getShortMa());
            signal.setMa60(result.getLongMa());
            signal.setSignalMessage(result.getMessage());
            signal.setSourceTimestamp(result.getSourceTimestamp());
            signalDao.upsertCloseSignal(signal);
            summary.signalCount++;
        } catch (RuntimeException exception) {
            summary.failedCount++;
            log.warn("generate close signal failed, strategyId={}, securityId={}: {}",
                    strategy.getStrategyId(), item == null ? null : item.getSecurityId(), exception.getMessage());
        }
    }

    private boolean ownedGroup(Long groupId, Long employeeId) {
        if (groupId == null) return false;
        QuantWatchlistGroupEntity group = groupDao.selectById(groupId);
        return group != null && employeeId.equals(group.getEmployeeId()) && !Boolean.TRUE.equals(group.getDeletedFlag());
    }

    private boolean buyAllowed(QuantStrategyEntity strategy) {
        try {
            QuantRiskGateService.EvaluationSnapshot gate = riskGateService.evaluate(
                    strategy.getEmployeeId(), "CUSTOM", strategy.getStrategyId(), false);
            return gate != null && gate.getResult() != null && gate.getResult().isBuyAllowed();
        } catch (RuntimeException exception) {
            log.warn("close signal buy gate failed, strategyId={}: {}", strategy.getStrategyId(), exception.getMessage());
            return false;
        }
    }

    private int historyCount(String ruleJson) {
        int period = JSONObject.parseObject(ruleJson).getIntValue("longPeriod");
        if (period < 3 || period > 500) throw new IllegalArgumentException("长均线周期配置不合法");
        return period;
    }

    private boolean isBuySignal(String type) {
        return "BUY_WATCH".equals(type) || "TREND_UP".equals(type);
    }

    @Data
    public static class Summary {
        private int strategyCount;
        private int securityCount;
        private int signalCount;
        private int blockedCount;
        private int skippedCount;
        private int failedCount;
        private String message;
    }
}
