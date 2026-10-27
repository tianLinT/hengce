package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchForwardRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchPromotionReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchForwardRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPromotionReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.ResearchPromotionReviewForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantResearchPromotionReviewServiceTest {

    @Mock private QuantResearchForwardRunDao forwardRunDao;
    @Mock private QuantResearchPromotionReviewDao reviewDao;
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
}
