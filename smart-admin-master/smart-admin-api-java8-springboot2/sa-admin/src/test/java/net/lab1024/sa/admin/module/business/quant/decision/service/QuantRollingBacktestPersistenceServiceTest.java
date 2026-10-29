package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestSensitivityDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestWindowDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.RollingBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantRollingBacktestPersistenceServiceTest {

    @Mock private QuantRollingBacktestRunDao runDao;
    @Mock private QuantRollingBacktestWindowDao windowDao;
    @Mock private QuantRollingBacktestSensitivityDao sensitivityDao;
    @Mock private QuantStrategyVersionDao strategyVersionDao;
    @Mock private QuantStrategyGovernanceAuditService governanceAuditService;
    @InjectMocks private QuantRollingBacktestPersistenceService service;

    @Test
    void persistShouldPromotePassedHistoricalValidationToPaperStageAndAudit() {
        QuantStrategyVersionEntity version = version();
        when(strategyVersionDao.selectById(2L)).thenReturn(version);
        assignRunId();

        RollingBacktestResultVO result = result("READY_FOR_PAPER", "可进入模拟盘");
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        result.setFactorConfigFingerprint(QuantFactorConfigFingerprint.of(config));
        service.persist(7L, form(), config, result);

        ArgumentCaptor<QuantRollingBacktestRunEntity> runCaptor =
                ArgumentCaptor.forClass(QuantRollingBacktestRunEntity.class);
        verify(runDao).insert(runCaptor.capture());
        JSONObject parameters = JSON.parseObject(runCaptor.getValue().getParametersJson());
        assertEquals(result.getFactorConfigFingerprint(), parameters.getString("factorConfigFingerprint"));
        assertEquals(JSON.toJSONString(config), parameters.getJSONObject("strategyConfig").toJSONString());
        assertEquals(88L, result.getRunId());
        assertEquals(QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER, version.getValidationStatus());
        assertEquals(88L, version.getValidationRunId());
        assertTrue(version.getValidationNote().contains("可进入模拟盘"));
        verify(strategyVersionDao).updateById(version);
        verify(governanceAuditService).syncLifecycle(7L, version, "PAPER", version.getValidationNote());
        verify(governanceAuditService).record(any(), any(), any(), any(), any(), any());
    }

    @Test
    void persistShouldKeepFailedHistoricalValidationOutOfPaperStageAndAudit() {
        QuantStrategyVersionEntity version = version();
        when(strategyVersionDao.selectById(2L)).thenReturn(version);
        assignRunId();

        RollingBacktestResultVO result = result("FAILED", "滚动验证失败");
        service.persist(7L, form(), new QuantFactorConfigEntity(), result);

        assertEquals(QuantStrategyVersionService.VALIDATION_FAILED, version.getValidationStatus());
        assertEquals(88L, version.getValidationRunId());
        verify(governanceAuditService).syncLifecycle(7L, version, "TESTING", version.getValidationNote());
        verify(governanceAuditService).record(any(), any(), any(), any(), any(), any());
    }

    private void assignRunId() {
        doAnswer(invocation -> {
            QuantRollingBacktestRunEntity run = invocation.getArgument(0);
            run.setRunId(88L);
            return 1;
        }).when(runDao).insert(any(QuantRollingBacktestRunEntity.class));
    }

    private RollingBacktestForm form() {
        RollingBacktestForm form = new RollingBacktestForm();
        form.setStrategyVersionId(2L);
        return form;
    }

    private RollingBacktestResultVO result(String conclusion, String label) {
        RollingBacktestResultVO result = new RollingBacktestResultVO();
        result.setConclusion(conclusion);
        result.setConclusionLabel(label);
        result.setDescription("测试结论证据");
        return result;
    }

    private QuantStrategyVersionEntity version() {
        QuantStrategyVersionEntity version = new QuantStrategyVersionEntity();
        version.setVersionId(2L);
        version.setVersionName("候选版本");
        version.setActiveFlag(false);
        version.setValidationStatus(QuantStrategyVersionService.VALIDATION_RUNNING);
        return version;
    }
}
