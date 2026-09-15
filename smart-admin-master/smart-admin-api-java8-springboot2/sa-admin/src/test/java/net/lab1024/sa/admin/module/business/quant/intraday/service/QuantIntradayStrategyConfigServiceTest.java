package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayRunDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayStrategyConfigDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayConfigSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantIntradayStrategyConfigServiceTest {

    @Mock private QuantIntradayStrategyConfigDao configDao;
    @Mock private QuantIntradayReplayRunDao runDao;
    @Mock private QuantIntradayReplayDecisionDao decisionDao;
    @Mock private QuantMinuteBarService minuteBarService;
    @InjectMocks private QuantIntradayStrategyConfigService service;

    @Test
    void shadowVersionDoesNotRequirePromotionEvidence() {
        QuantIntradayConfigSaveForm form = form(true);

        assertDoesNotThrow(() -> service.validate(form, 7L));
        verify(runDao, never()).selectById(anyLong());
    }

    @Test
    void nonShadowVersionCannotSkipReplayEvidence() {
        assertThrows(BusinessException.class, () -> service.validate(form(false), 7L));
    }

    @Test
    void acceptsMatchingPositiveReplaySetWithBothConfirmationOutcomes() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        QuantIntradayStrategyConfigEntity source = source(form);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source);
        when(runDao.selectList(any())).thenReturn(runs);
        when(minuteBarService.list(anyLong(), any(LocalDate.class), any())).thenReturn(minuteBars());
        stubConfirmationCohorts();

        assertDoesNotThrow(() -> service.validate(form, 7L));
    }

    @Test
    void rejectsPromotionWhenConfirmationCohortUnderperformsRejectedCohort() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        for (int index = 0; index < runs.size(); index++) {
            runs.get(index).setNetReturnPct(new BigDecimal(index < 10 ? "0.10" : "0.50"));
        }
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source(form));
        when(runDao.selectList(any())).thenReturn(runs);
        when(minuteBarService.list(anyLong(), any(LocalDate.class), any())).thenReturn(minuteBars());
        stubConfirmationCohorts();

        assertThrows(BusinessException.class, () -> service.validate(form, 7L));
    }

    @Test
    void readinessReportsConfirmationLiftAndWinRates() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        for (int index = 0; index < runs.size(); index++) {
            runs.get(index).setNetReturnPct(new BigDecimal(index < 10 ? "0.60" : "0.20"));
        }
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source(form));
        when(runDao.selectList(any())).thenReturn(runs);
        when(minuteBarService.list(anyLong(), any(LocalDate.class), any())).thenReturn(minuteBars());
        stubConfirmationCohorts();

        net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayPromotionReadinessVO result =
                service.promotionReadiness(form, 7L);

        assertTrue(result.getReady());
        assertEquals(10, result.getConfirmedOutcomeSamples());
        assertEquals(10, result.getRejectedOutcomeSamples());
        assertEquals(0, new BigDecimal("0.400000").compareTo(result.getConfirmationNetLiftPct()));
        assertEquals(0, new BigDecimal("100.00").compareTo(result.getConfirmedWinRatePct()));
        assertFalse(result.getMessage().isEmpty());
    }

    @Test
    void rejectsPromotionWhenConfirmationAverageDependsOnOneOutlierButWinRateIsWorse() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        for (int index = 0; index < runs.size(); index++) {
            String value = index == 0 ? "5.00" : index < 10 ? "-0.10" : "0.20";
            runs.get(index).setNetReturnPct(new BigDecimal(value));
        }
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source(form));
        when(runDao.selectList(any())).thenReturn(runs);
        when(minuteBarService.list(anyLong(), any(LocalDate.class), any())).thenReturn(minuteBars());
        stubConfirmationCohorts();

        assertThrows(BusinessException.class, () -> service.validate(form, 7L));
    }

    @Test
    void minuteDataFailuresBecomeUnavailableEvidenceInsteadOfBreakingPreview() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source(form));
        when(runDao.selectList(any())).thenReturn(runs);
        when(minuteBarService.list(anyLong(), any(LocalDate.class), any())).thenThrow(new IllegalStateException("minute data unavailable"));

        net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayPromotionReadinessVO result =
                service.promotionReadiness(form, 7L);

        assertFalse(result.getReady());
        assertEquals(20, result.getUnavailableOutcomeSamples());
        assertEquals(0, result.getConfirmedOutcomeSamples());
        assertEquals(0, result.getRejectedOutcomeSamples());
    }

    @Test
    void rejectsEvidenceProducedByDifferentParameters() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        QuantIntradayStrategyConfigEntity source = source(form);
        source.setBuyScore(form.getBuyScore() + 1);
        QuantIntradayReplayRunEntity anchor = runs(1).get(0);
        when(runDao.selectById(1L)).thenReturn(anchor);
        when(configDao.selectById(9L)).thenReturn(source);

        assertThrows(BusinessException.class, () -> service.validate(form, 7L));
    }

    @Test
    void repeatedRunsOfSameSecurityAndDateCannotReachSampleThreshold() {
        QuantIntradayConfigSaveForm form = form(false);
        form.setEvidenceReplayRunId(1L);
        QuantIntradayStrategyConfigEntity source = source(form);
        List<QuantIntradayReplayRunEntity> runs = runs(20);
        runs.forEach(item -> item.setTradeDate(LocalDate.of(2026, 8, 1)));
        when(runDao.selectById(1L)).thenReturn(runs.get(0));
        when(configDao.selectById(9L)).thenReturn(source);
        when(runDao.selectList(any())).thenReturn(runs);

        assertThrows(BusinessException.class, () -> service.validate(form, 7L));
    }

    private QuantIntradayConfigSaveForm form(boolean shadow) {
        QuantIntradayConfigSaveForm form = new QuantIntradayConfigSaveForm();
        form.setVersionName("test");
        form.setShadowModeFlag(shadow);
        return form;
    }

    private QuantIntradayStrategyConfigEntity source(QuantIntradayConfigSaveForm form) {
        QuantIntradayStrategyConfigEntity value = new QuantIntradayStrategyConfigEntity();
        value.setConfigId(9L); value.setShadowModeFlag(true);
        value.setMainPeriod(form.getMainPeriod()); value.setConfirmBars(form.getConfirmBars());
        value.setCooldownMinutes(form.getCooldownMinutes()); value.setFreshnessSeconds(form.getFreshnessSeconds());
        value.setVwapWeight(form.getVwapWeight()); value.setTrendWeight(form.getTrendWeight());
        value.setMomentumWeight(form.getMomentumWeight()); value.setVolumeWeight(form.getVolumeWeight());
        value.setOpeningRangeWeight(form.getOpeningRangeWeight());
        value.setRelativeStrengthWeight(form.getRelativeStrengthWeight()); value.setRiskWeight(form.getRiskWeight());
        value.setBuyScore(form.getBuyScore()); value.setAddScore(form.getAddScore());
        value.setReduceScore(form.getReduceScore()); value.setSellScore(form.getSellScore());
        value.setMaxVwapDeviationPct(form.getMaxVwapDeviationPct()); value.setVwapEnableTime(form.getVwapEnableTime());
        value.setMinVolumeProgressPct(form.getMinVolumeProgressPct());
        value.setMinAvgMinuteAmount(form.getMinAvgMinuteAmount());
        value.setMaxParticipationPct(form.getMaxParticipationPct()); value.setResumeWarmupBars(form.getResumeWarmupBars());
        value.setMaxIntradayDrawdownPct(form.getMaxIntradayDrawdownPct());
        return value;
    }

    private List<QuantIntradayReplayRunEntity> runs(int count) {
        List<QuantIntradayReplayRunEntity> values = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            QuantIntradayReplayRunEntity run = new QuantIntradayReplayRunEntity();
            run.setRunId((long) index + 1); run.setEmployeeId(7L); run.setSecurityId(100L);
            run.setConfigId(9L); run.setTradeDate(LocalDate.of(2026, 8, 1).plusDays(index));
            run.setRunStatus("SUCCESS"); run.setNetReturnPct(new BigDecimal("0.50"));
            values.add(run);
        }
        return values;
    }

    private void stubConfirmationCohorts() {
        AtomicInteger calls = new AtomicInteger();
        when(decisionDao.selectList(any())).thenAnswer(invocation ->
                Arrays.asList(decision(calls.getAndIncrement() < 10)));
    }

    private QuantIntradayReplayDecisionEntity decision(boolean confirmed) {
        QuantIntradayReplayDecisionEntity value = new QuantIntradayReplayDecisionEntity();
        value.setSignalTime(LocalDateTime.of(2026, 8, 1, confirmed ? 10 : 10, confirmed ? 0 : 5));
        value.setAction("BUY_PROBE");
        value.setExecutableFlag(true);
        return value;
    }

    private List<MinuteKlineVO> minuteBars() {
        LocalDateTime base = LocalDateTime.of(2026, 8, 1, 10, 0);
        return Arrays.asList(bar(base.plusMinutes(1), "10.00", "10.10"),
                bar(base.plusMinutes(2), "10.10", "10.20"),
                bar(base.plusMinutes(6), "10.20", "10.10"),
                bar(base.plusMinutes(7), "10.10", "10.00"));
    }

    private MinuteKlineVO bar(LocalDateTime end, String open, String close) {
        MinuteKlineVO value = new MinuteKlineVO();
        value.setBarStart(end.minusMinutes(1)); value.setBarEnd(end);
        value.setOpenPrice(new BigDecimal(open)); value.setClosePrice(new BigDecimal(close));
        value.setHighPrice(new BigDecimal(open).max(new BigDecimal(close)).add(new BigDecimal("0.01")));
        value.setLowPrice(new BigDecimal(open).min(new BigDecimal(close)).subtract(new BigDecimal("0.01")));
        return value;
    }
}
