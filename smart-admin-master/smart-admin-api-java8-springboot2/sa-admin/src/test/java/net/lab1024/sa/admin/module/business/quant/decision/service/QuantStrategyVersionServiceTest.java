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

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    @Mock
    private QuantStrategyGovernanceAuditService governanceAuditService;
    @InjectMocks
    private QuantStrategyVersionService service;

    @Test
    void listShouldExposeActivationDecisionFromValidationStatus() {
        QuantStrategyVersionEntity unvalidated = version(1L, false, QuantStrategyVersionService.VALIDATION_UNVALIDATED);
        QuantStrategyVersionEntity failed = version(2L, false, QuantStrategyVersionService.VALIDATION_FAILED);
        QuantStrategyVersionEntity ready = version(3L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        QuantStrategyVersionEntity paperValidated = version(4L, false, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        QuantStrategyVersionEntity validating = version(5L, false, QuantStrategyVersionService.VALIDATION_RUNNING);
        QuantStrategyVersionEntity demoted = version(6L, false, QuantStrategyVersionService.VALIDATION_DEMOTED);
        when(strategyVersionDao.selectList(any())).thenReturn(Arrays.asList(
                unvalidated, failed, ready, paperValidated, validating, demoted));

        List<QuantStrategyVersionEntity> result = service.list();

        assertFalse(result.get(0).getActivationAllowed());
        assertTrue(result.get(0).getActivationBlockReason().contains("尚未通过"));
        assertFalse(result.get(1).getActivationAllowed());
        assertTrue(result.get(1).getActivationBlockReason().contains("禁止启用"));
        assertFalse(result.get(2).getActivationAllowed());
        assertTrue(result.get(2).getActivationBlockReason().contains("模拟验证"));
        assertTrue(result.get(3).getActivationAllowed());
        assertEquals("HISTORICAL_VALIDATING", result.get(4).getGovernanceStatus());
        assertEquals("历史验证中", result.get(4).getGovernanceStatusLabel());
        assertFalse(result.get(5).getActivationAllowed());
        assertEquals("DEMOTED", result.get(5).getGovernanceStatus());
        assertTrue(result.get(5).getActivationBlockReason().contains("不能再次启用"));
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
    void activateAndValidationShouldRejectDemotedVersion() {
        QuantStrategyVersionEntity demoted = version(2L, false, QuantStrategyVersionService.VALIDATION_DEMOTED);
        when(strategyVersionDao.selectById(2L)).thenReturn(demoted);

        ResponseDTO<String> activate = service.activate(7L, 2L);
        ResponseDTO<String> validate = service.beginHistoricalValidation(7L, 2L);
        ResponseDTO<String> delete = service.delete(2L);

        assertFalse(activate.getOk());
        assertFalse(validate.getOk());
        assertFalse(delete.getOk());
        assertTrue(validate.getMsg().contains("复制为新版本"));
        assertTrue(delete.getMsg().contains("审计证据"));
        verify(strategyVersionDao, never()).updateById(any());
        verify(strategyVersionDao, never()).deleteById(2L);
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
        verify(governanceAuditService).syncLifecycle(7L, ready, "PAPER", ready.getValidationNote());
        verify(governanceAuditService).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void demoteShouldRequireCurrentActiveAndPaperValidatedFallback() {
        QuantStrategyVersionEntity inactive = version(1L, false, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        when(strategyVersionDao.selectById(1L)).thenReturn(inactive);

        ResponseDTO<String> inactiveResponse = service.demote(7L, 1L, 2L,
                "当前版本前向表现持续恶化，需要执行正式降级");

        assertFalse(inactiveResponse.getOk());
        assertTrue(inactiveResponse.getMsg().contains("当前正式启用版本"));

        QuantStrategyVersionEntity active = version(1L, true, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        QuantStrategyVersionEntity unvalidated = version(2L, false, QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER);
        when(strategyVersionDao.selectById(1L)).thenReturn(active);
        when(strategyVersionDao.selectById(2L)).thenReturn(unvalidated);

        ResponseDTO<String> fallbackResponse = service.demote(7L, 1L, 2L,
                "当前版本前向表现持续恶化，需要执行正式降级");

        assertFalse(fallbackResponse.getOk());
        assertTrue(fallbackResponse.getMsg().contains("完成模拟验证"));
        verify(factorConfigService, never()).applyVersion(any());
    }

    @Test
    void demoteShouldSwitchChampionAndWriteAudit() {
        QuantStrategyVersionEntity active = version(1L, true, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        QuantStrategyVersionEntity fallback = version(2L, false, QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED);
        when(strategyVersionDao.selectById(1L)).thenReturn(active);
        when(strategyVersionDao.selectById(2L)).thenReturn(fallback);

        ResponseDTO<String> response = service.demote(7L, 1L, 2L,
                "前向超额收益和回撤连续恶化，人工审核决定回退");

        assertTrue(response.getOk());
        assertFalse(active.getActiveFlag());
        assertEquals(QuantStrategyVersionService.VALIDATION_DEMOTED, active.getValidationStatus());
        assertTrue(fallback.getActiveFlag());
        verify(strategyVersionDao).updateById(active);
        verify(strategyVersionDao).updateById(fallback);
        verify(factorConfigService).applyVersion(fallback);
        verify(governanceAuditService).syncLifecycle(7L, active, "RETIRED", active.getValidationNote());
        verify(governanceAuditService).syncLifecycle(7L, fallback, "ACTIVE", "由版本#1正式降级后回退启用");
        verify(governanceAuditService).record(any(), any(), any(), any(), any(), any());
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
