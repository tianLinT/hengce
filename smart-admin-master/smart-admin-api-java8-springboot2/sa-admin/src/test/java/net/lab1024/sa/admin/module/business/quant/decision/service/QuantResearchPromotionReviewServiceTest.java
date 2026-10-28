package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchForwardRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchPromotionReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchForwardRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPromotionReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.ResearchPromotionReviewForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPortfolioObservationVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;

@ExtendWith(MockitoExtension.class)
class QuantResearchPromotionReviewServiceTest {

    @Mock private QuantResearchForwardRunDao forwardRunDao;
    @Mock private QuantResearchPromotionReviewDao reviewDao;
    @Mock private QuantTradeCalendarDao tradeCalendarDao;
    @InjectMocks private QuantResearchPromotionReviewService service;

    @Test
    void shouldRejectApprovalBeforeSixtyDayGate() {
        QuantResearchForwardRunEntity run = new QuantResearchForwardRunEntity();
        run.setForwardRunId(6L);
        run.setBaselineValidationRunId(30L);
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setBaselineValidationRunId(30L);
        result.setAvailableDateCount(0);
        result.setCheckpointStatus("WAITING_20_DAYS");
        result.setAllHorizonsQualified(false);
        run.setResultJson(JSON.toJSONString(result));
        when(forwardRunDao.selectLatest(1L)).thenReturn(run);
        ResearchPromotionReviewForm form = new ResearchPromotionReviewForm();
        form.setDecision(QuantResearchPromotionReviewService.APPROVE_LIMITED_TRIAL);
        form.setReviewComment("当前证据不足但尝试提前批准受限试用");

        ResponseDTO<?> response = service.submit(1L, form);

        assertFalse(response.getOk());
        verify(reviewDao, never()).insert(any());
    }

    @Test
    void shouldInvalidateOldApprovalWhenCurrentEvidenceNoLongerPasses() {
        QuantResearchForwardRunEntity run = earlyRun();
        QuantResearchPromotionReviewEntity review = new QuantResearchPromotionReviewEntity();
        review.setDecision(QuantResearchPromotionReviewService.APPROVE_LIMITED_TRIAL);
        when(forwardRunDao.selectLatest(1L)).thenReturn(run);
        when(reviewDao.selectLatestForRun(1L, 6L)).thenReturn(review);

        ResearchPromotionReadinessVO result = service.readiness(1L);

        assertFalse(result.getEligibleForReview());
        assertEquals("WAITING_DATA", result.getReadinessStatus());
        assertEquals(QuantResearchPromotionReviewService.APPROVE_LIMITED_TRIAL,
                result.getLatestReview().getDecision());
    }

    @Test
    void shouldRejectLimitedTrialApprovalBoundToAnotherVersion() {
        QuantResearchForwardRunEntity run = readyRun(8L);
        when(forwardRunDao.selectLatest(1L)).thenReturn(run);

        ResponseDTO<String> response = service.verifyApprovedLimitedTrialForVersion(1L, 9L);

        assertFalse(response.getOk());
        assertTrue(response.getMsg().contains("不属于该策略版本"));
        verify(reviewDao, never()).selectLatestForRun(any(), any());
    }

    @Test
    void shouldRejectLegacyForwardEvidenceWithoutVersionBinding() {
        QuantResearchForwardRunEntity run = readyRun(null);
        when(forwardRunDao.selectLatest(1L)).thenReturn(run);

        ResponseDTO<String> response = service.verifyApprovedLimitedTrialForVersion(1L, 9L);

        assertFalse(response.getOk());
        assertTrue(response.getMsg().contains("没有策略版本绑定"));
    }

    @Test
    void shouldAcceptFreshApprovedEvidenceForExactVersion() {
        QuantResearchForwardRunEntity run = readyRun(9L);
        QuantResearchPromotionReviewEntity review = new QuantResearchPromotionReviewEntity();
        review.setDecision(QuantResearchPromotionReviewService.APPROVE_LIMITED_TRIAL);
        when(forwardRunDao.selectLatest(1L)).thenReturn(run);
        when(tradeCalendarDao.selectLatestLocalQuoteDate()).thenReturn(LocalDate.of(2026, 10, 27));
        when(reviewDao.selectLatestForRun(1L, 6L)).thenReturn(review);

        ResponseDTO<String> response = service.verifyApprovedLimitedTrialForVersion(1L, 9L);

        assertTrue(response.getOk());
    }

    private QuantResearchForwardRunEntity earlyRun() {
        QuantResearchForwardRunEntity run = new QuantResearchForwardRunEntity();
        run.setForwardRunId(6L);
        run.setBaselineValidationRunId(30L);
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setBaselineValidationRunId(30L);
        result.setAvailableDateCount(0);
        result.setCheckpointStatus("WAITING_20_DAYS");
        result.setAllHorizonsQualified(false);
        run.setResultJson(JSON.toJSONString(result));
        return run;
    }

    private QuantResearchForwardRunEntity readyRun(Long strategyVersionId) {
        QuantResearchForwardRunEntity run = new QuantResearchForwardRunEntity();
        run.setForwardRunId(6L);
        run.setBaselineValidationRunId(30L);
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setBaselineValidationRunId(30L);
        result.setStrategyVersionId(strategyVersionId);
        result.setAvailableDateCount(60);
        result.setCheckpointStatus("CHECKPOINT_60_REVIEW");
        result.setCheckpointStatusLabel("60日检查点待人工审核");
        result.setAllHorizonsQualified(true);
        result.setTopKCount(20);
        result.setTopKIndustryCap(4);
        result.setObservationEndDate(LocalDate.of(2026, 10, 27));
        result.setBaselineConfigurationChecksum("baseline-configuration-checksum");
        result.setBaselineEvidenceChecksum("baseline-evidence-checksum");
        ResearchPortfolioObservationVO portfolio = new ResearchPortfolioObservationVO();
        portfolio.setFullyMatureSelectionCount(1200);
        portfolio.setAverageTurnoverPct(new BigDecimal("30.00"));
        portfolio.setMaximumIndustryConcentrationPct(new BigDecimal("20.00"));
        portfolio.getHorizons().add(horizon(5));
        portfolio.getHorizons().add(horizon(10));
        portfolio.getHorizons().add(horizon(20));
        result.setPortfolioObservation(portfolio);
        QuantResearchEvidenceChecksum.sealForward(result);
        run.setResultJson(JSON.toJSONString(result));
        return run;
    }

    private ResearchPortfolioObservationVO.HorizonSummaryVO horizon(int holdingDays) {
        ResearchPortfolioObservationVO.HorizonSummaryVO item =
                new ResearchPortfolioObservationVO.HorizonSummaryVO();
        item.setHoldingDays(holdingDays);
        item.setMatureDateCount(60);
        item.setAverageGrossReturnPct(new BigDecimal("1.00"));
        item.setAverageRelativeReturnPct(new BigDecimal("0.20"));
        return item;
    }
}
