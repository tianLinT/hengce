package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorAuditDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantStrategyLifecycleDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/** Writes strategy governance transitions to the existing monitoring audit ledger. */
@Service
public class QuantStrategyGovernanceAuditService {

    private static final String FACTOR_VERSION = "FACTOR_VERSION";

    @Resource private QuantMonitorAuditDao auditDao;
    @Resource private QuantStrategyLifecycleDao lifecycleDao;

    public void record(Long employeeId, String operationType, Long versionId,
                       Object beforeValue, Object afterValue, String reason) {
        if (employeeId == null) return;
        QuantMonitorAuditEntity audit = new QuantMonitorAuditEntity();
        audit.setEmployeeId(employeeId);
        audit.setOperationType(operationType);
        audit.setTargetType(FACTOR_VERSION);
        audit.setTargetId(versionId);
        audit.setBeforeValue(beforeValue == null ? null : JSON.toJSONString(beforeValue));
        audit.setAfterValue(afterValue == null ? null : JSON.toJSONString(afterValue));
        audit.setOperationReason(reason);
        audit.setOperatorId(employeeId);
        audit.setCreateTime(LocalDateTime.now().withNano(0));
        auditDao.insert(audit);
    }

    public void syncLifecycle(Long employeeId, QuantStrategyVersionEntity version,
                              String state, String reason) {
        if (employeeId == null || version == null || version.getVersionId() == null) return;
        QuantStrategyLifecycleEntity lifecycle = lifecycleDao.selectOne(
                new LambdaQueryWrapper<QuantStrategyLifecycleEntity>()
                        .eq(QuantStrategyLifecycleEntity::getEmployeeId, employeeId)
                        .eq(QuantStrategyLifecycleEntity::getStrategyScope, FACTOR_VERSION)
                        .eq(QuantStrategyLifecycleEntity::getStrategyRefId, version.getVersionId())
                        .last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now().withNano(0);
        if (lifecycle == null) {
            lifecycle = new QuantStrategyLifecycleEntity();
            lifecycle.setEmployeeId(employeeId);
            lifecycle.setStrategyScope(FACTOR_VERSION);
            lifecycle.setStrategyRefId(version.getVersionId());
            lifecycle.setStrategyName(version.getVersionName());
            lifecycle.setCreateTime(now);
        }
        lifecycle.setStrategyName(version.getVersionName());
        lifecycle.setStrategyState(state);
        lifecycle.setStateReason(reason);
        lifecycle.setChangedBy(employeeId);
        lifecycle.setStateChangedTime(now);
        lifecycle.setUpdateTime(now);
        if (lifecycle.getLifecycleId() == null) lifecycleDao.insert(lifecycle);
        else lifecycleDao.updateById(lifecycle);
    }
}
