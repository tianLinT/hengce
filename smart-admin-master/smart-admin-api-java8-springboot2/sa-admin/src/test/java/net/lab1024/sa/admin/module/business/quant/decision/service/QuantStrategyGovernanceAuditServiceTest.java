package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorAuditDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantStrategyLifecycleDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantStrategyGovernanceAuditServiceTest {

    @Mock private QuantMonitorAuditDao auditDao;
    @Mock private QuantStrategyLifecycleDao lifecycleDao;
    @InjectMocks private QuantStrategyGovernanceAuditService service;

    @Test
    void recordShouldPersistOperatorReasonTimeAndBeforeAfterEvidence() {
        service.record(7L, "STRATEGY_DEMOTE", 12L,
                Collections.singletonMap("state", "ACTIVE"),
                Collections.singletonMap("state", "DEMOTED"),
                "连续前向证据恶化，人工审核决定降级");

        ArgumentCaptor<QuantMonitorAuditEntity> captor = ArgumentCaptor.forClass(QuantMonitorAuditEntity.class);
        verify(auditDao).insert(captor.capture());
        QuantMonitorAuditEntity audit = captor.getValue();
        assertEquals(7L, audit.getEmployeeId());
        assertEquals(7L, audit.getOperatorId());
        assertEquals(12L, audit.getTargetId());
        assertEquals("FACTOR_VERSION", audit.getTargetType());
        assertEquals("STRATEGY_DEMOTE", audit.getOperationType());
        assertTrue(audit.getBeforeValue().contains("ACTIVE"));
        assertTrue(audit.getAfterValue().contains("DEMOTED"));
        assertEquals("连续前向证据恶化，人工审核决定降级", audit.getOperationReason());
        assertNotNull(audit.getCreateTime());
    }

    @Test
    void syncLifecycleShouldCreateTraceableFactorVersionState() {
        when(lifecycleDao.selectOne(any())).thenReturn(null);
        QuantStrategyVersionEntity version = new QuantStrategyVersionEntity();
        version.setVersionId(12L);
        version.setVersionName("研究候选12");

        service.syncLifecycle(7L, version, "RETIRED", "正式降级：前向证据恶化");

        ArgumentCaptor<QuantStrategyLifecycleEntity> captor =
                ArgumentCaptor.forClass(QuantStrategyLifecycleEntity.class);
        verify(lifecycleDao).insert(captor.capture());
        QuantStrategyLifecycleEntity lifecycle = captor.getValue();
        assertEquals(7L, lifecycle.getEmployeeId());
        assertEquals("FACTOR_VERSION", lifecycle.getStrategyScope());
        assertEquals(12L, lifecycle.getStrategyRefId());
        assertEquals("RETIRED", lifecycle.getStrategyState());
        assertEquals("正式降级：前向证据恶化", lifecycle.getStateReason());
        assertEquals(7L, lifecycle.getChangedBy());
        assertNotNull(lifecycle.getStateChangedTime());
    }
}
