package net.lab1024.sa.admin.module.business.quant.strategy.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantStrategyCloseSignalServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 9, 3);
    private static final String RULE = "{\"shortPeriod\":2,\"longPeriod\":3}";

    @Mock private QuantStrategyDao strategyDao;
    @Mock private QuantStrategyBindingDao bindingDao;
    @Mock private QuantWatchlistGroupDao groupDao;
    @Mock private QuantWatchlistItemDao itemDao;
    @Mock private QuantDailyQuoteDao dailyQuoteDao;
    @Mock private QuantSignalDao signalDao;
    @Mock private QuantRiskGateService riskGateService;
    @Mock private QuantStrategyCloseSignalEngine signalEngine;
    @InjectMocks private QuantStrategyCloseSignalService service;

    @Test
    void enabledOwnedStrategyMustUpsertCloseSignal() {
        arrangeOwnedStrategy(true);
        QuantStrategyCloseSignalEngine.Result result = result("TREND_UP");
        when(signalEngine.evaluate(eq(RULE), eq(DAY), anyList())).thenReturn(result);

        QuantStrategyCloseSignalService.Summary summary = service.generate(DAY);

        assertEquals(1, summary.getSignalCount());
        ArgumentCaptor<QuantSignalEntity> captor = ArgumentCaptor.forClass(QuantSignalEntity.class);
        verify(signalDao).upsertCloseSignal(captor.capture());
        assertEquals("CLOSE", captor.getValue().getSignalStage());
        assertEquals("TREND_UP", captor.getValue().getSignalType());
        assertEquals(DAY, captor.getValue().getTradeDate());
    }

    @Test
    void blockedBuySignalMustNotBePersisted() {
        arrangeOwnedStrategy(false);
        when(signalEngine.evaluate(eq(RULE), eq(DAY), anyList())).thenReturn(result("BUY_WATCH"));

        QuantStrategyCloseSignalService.Summary summary = service.generate(DAY);

        assertEquals(1, summary.getBlockedCount());
        verify(signalDao, never()).upsertCloseSignal(any());
    }

    @Test
    void foreignWatchlistBindingMustBeRejectedBeforeReadingQuotes() {
        QuantStrategyEntity strategy = strategy();
        when(strategyDao.selectList(any())).thenReturn(Collections.singletonList(strategy));
        QuantStrategyBindingEntity binding = new QuantStrategyBindingEntity();
        binding.setTargetId(9L);
        when(bindingDao.selectOne(any())).thenReturn(binding);
        QuantWatchlistGroupEntity foreign = new QuantWatchlistGroupEntity();
        foreign.setEmployeeId(99L);
        foreign.setDeletedFlag(false);
        when(groupDao.selectById(9L)).thenReturn(foreign);

        QuantStrategyCloseSignalService.Summary summary = service.generate(DAY);

        assertEquals(1, summary.getFailedCount());
        verifyNoInteractions(itemDao, dailyQuoteDao, signalDao, riskGateService, signalEngine);
    }

    private void arrangeOwnedStrategy(boolean buyAllowed) {
        QuantStrategyEntity strategy = strategy();
        when(strategyDao.selectList(any())).thenReturn(Collections.singletonList(strategy));
        QuantStrategyBindingEntity binding = new QuantStrategyBindingEntity();
        binding.setTargetId(9L);
        when(bindingDao.selectOne(any())).thenReturn(binding);
        QuantWatchlistGroupEntity group = new QuantWatchlistGroupEntity();
        group.setEmployeeId(7L);
        group.setDeletedFlag(false);
        when(groupDao.selectById(9L)).thenReturn(group);
        QuantWatchlistItemEntity item = new QuantWatchlistItemEntity();
        item.setSecurityId(11L);
        when(itemDao.selectList(any())).thenReturn(Collections.singletonList(item));
        when(dailyQuoteDao.selectRecentKlinesThroughDate(11L, "forward", DAY, 3))
                .thenReturn(Collections.singletonList(new QuantDailyQuoteEntity()));
        QuantRiskGateResult gateResult = new QuantRiskGateResult();
        if (!buyAllowed) gateResult.block("TEST", "ACCOUNT", "WARNING", "测试门禁");
        QuantRiskGateService.EvaluationSnapshot gate = new QuantRiskGateService.EvaluationSnapshot();
        gate.setResult(gateResult);
        when(riskGateService.evaluate(7L, "CUSTOM", 3L, false)).thenReturn(gate);
    }

    private QuantStrategyEntity strategy() {
        QuantStrategyEntity strategy = new QuantStrategyEntity();
        strategy.setStrategyId(3L);
        strategy.setEmployeeId(7L);
        strategy.setRuleJson(RULE);
        strategy.setEnabledFlag(true);
        strategy.setDeletedFlag(false);
        return strategy;
    }

    private QuantStrategyCloseSignalEngine.Result result(String type) {
        QuantStrategyCloseSignalEngine.Result result = new QuantStrategyCloseSignalEngine.Result();
        result.setSignalType(type);
        result.setMessage("测试收盘信号");
        result.setTriggerPrice(new BigDecimal("10"));
        result.setShortMa(new BigDecimal("9"));
        result.setLongMa(new BigDecimal("8"));
        result.setSourceTimestamp(1000L);
        return result;
    }
}
