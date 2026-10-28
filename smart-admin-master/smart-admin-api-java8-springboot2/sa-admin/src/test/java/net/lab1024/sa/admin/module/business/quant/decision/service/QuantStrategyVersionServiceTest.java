package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantStrategyVersionServiceTest {

    @Mock
    private QuantStrategyVersionDao strategyVersionDao;
    @Mock
    private QuantFactorConfigService factorConfigService;
    @Mock
    private QuantResearchPromotionReviewService researchPromotionReviewService;
    @InjectMocks
    private QuantStrategyVersionService service;

    @Test
    void listShouldExposeActivationDecisionFromValidationStatus() {
        QuantStrategyVersionEntity unvalidated = version(1L, false, QuantStrategyVersionService.VALIDATION_UNVALIDATED);
        QuantStrategyVersionEntity failed = version(2L, false, QuantStrategyVersionService.VALIDATION_FAILED);
        QuantStrategyVersionEntity ready = version(3L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        QuantStrategyVersionEntity paperValidated = version(4L, false, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        when(strategyVersionDao.selectList(any())).thenReturn(Arrays.asList(unvalidated, failed, ready, paperValidated));

        List<QuantStrategyVersionEntity> result = service.list();

        assertFalse(result.get(0).getActivationAllowed());
        assertTrue(result.get(0).getActivationBlockReason().contains("尚未通过"));
        assertFalse(result.get(1).getActivationAllowed());
        assertTrue(result.get(1).getActivationBlockReason().contains("禁止启用"));
        assertFalse(result.get(2).getActivationAllowed());
        assertTrue(result.get(2).getActivationBlockReason().contains("模拟验证"));
        assertTrue(result.get(3).getActivationAllowed());
    }

    @Test
    void activateShouldRejectVersionWithoutRollingValidationEvidence() {
        QuantStrategyVersionEntity unvalidated = version(1L, false, QuantStrategyVersionService.VALIDATION_UNVALIDATED);
        when(strategyVersionDao.selectById(1L)).thenReturn(unvalidated);

        ResponseDTO<String> response = service.activate(1L);

        assertFalse(response.getOk());
        verify(strategyVersionDao, never()).updateById(any());
        verify(factorConfigService, never()).applyVersion(any());
    }

    @Test
    void activateShouldRejectFailedVersionEvenAfterFrontendConfirmation() {
        QuantStrategyVersionEntity failed = version(2L, false, QuantStrategyVersionService.VALIDATION_FAILED);
        when(strategyVersionDao.selectById(2L)).thenReturn(failed);

        ResponseDTO<String> response = service.activate(2L);

        assertFalse(response.getOk());
        verify(strategyVersionDao, never()).updateById(any());
        verify(factorConfigService, never()).applyVersion(any());
    }

    @Test
    void activateShouldRejectVersionThatOnlyPassedRollingValidation() {
        QuantStrategyVersionEntity ready = version(2L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        when(strategyVersionDao.selectById(2L)).thenReturn(ready);

        ResponseDTO<String> response = service.activate(2L);

        assertFalse(response.getOk());
        verify(strategyVersionDao, never()).updateById(any());
        verify(factorConfigService, never()).applyVersion(any());
    }

    @Test
    void activateShouldAllowOnlyPaperValidatedVersion() {
        QuantStrategyVersionEntity ready = version(2L, false, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        QuantStrategyVersionEntity oldActive = version(1L, true, QuantStrategyVersionService.VALIDATION_LEGACY_ACTIVE);
        when(strategyVersionDao.selectById(2L)).thenReturn(ready);
        when(strategyVersionDao.selectList(any())).thenReturn(Collections.singletonList(oldActive));

        ResponseDTO<String> response = service.activate(2L);

        assertTrue(response.getOk());
        verify(strategyVersionDao, times(2)).updateById(any());
        verify(factorConfigService).applyVersion(ready);
    }

    @Test
    void markPaperValidatedShouldRequireSameVersionApproval() {
        QuantStrategyVersionEntity ready = version(2L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        when(strategyVersionDao.selectById(2L)).thenReturn(ready);
        when(researchPromotionReviewService.verifyApprovedLimitedTrialForVersion(7L, 2L))
                .thenReturn(ResponseDTO.userErrorParam("最新冻结前向结果不属于该策略版本"));

        ResponseDTO<String> response = service.markPaperValidated(7L, 2L, "模拟观察期表现稳定，风险指标符合要求");

        assertFalse(response.getOk());
        verify(strategyVersionDao, never()).updateById(any());
    }

    @Test
    void markPaperValidatedShouldPersistAuditedState() {
        QuantStrategyVersionEntity ready = version(2L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        when(strategyVersionDao.selectById(2L)).thenReturn(ready);
        when(researchPromotionReviewService.verifyApprovedLimitedTrialForVersion(7L, 2L))
                .thenReturn(ResponseDTO.ok());
        when(strategyVersionDao.updateById(ready)).thenReturn(1);

        ResponseDTO<String> response = service.markPaperValidated(7L, 2L, "模拟观察期表现稳定，风险指标符合要求");

        assertTrue(response.getOk());
        assertTrue(QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED.equals(ready.getValidationStatus()));
        assertTrue(ready.getValidationNote().contains("模拟观察期表现稳定"));
        verify(strategyVersionDao).updateById(ready);
    }

    private QuantStrategyVersionEntity version(Long id, boolean active, String validationStatus) {
        QuantStrategyVersionEntity result = new QuantStrategyVersionEntity();
        result.setVersionId(id);
        result.setVersionName("测试版本" + id);
        result.setActiveFlag(active);
        result.setValidationStatus(validationStatus);
        return result;
    }
}
