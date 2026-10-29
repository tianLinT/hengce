package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestSensitivityDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestWindowDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestSensitivityEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestWindowEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.RollingBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestSensitivityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 保存滚动验证结果。
 *
 * <p>历史行情读取和多窗口回测在事务外运行，仅最终结果写入使用独立短事务，
 * 避免计算期间长期占用 JDBC 连接，同时保证运行、窗口、敏感性和策略状态原子更新。</p>
 */
@Service
public class QuantRollingBacktestPersistenceService {

    @Resource private QuantRollingBacktestRunDao runDao;
    @Resource private QuantRollingBacktestWindowDao windowDao;
    @Resource private QuantRollingBacktestSensitivityDao sensitivityDao;
    @Resource private QuantStrategyVersionDao strategyVersionDao;
    @Resource private QuantStrategyGovernanceAuditService governanceAuditService;

    /** 使用独立短事务保存一次完整的滚动验证证据。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void persist(Long employeeId, RollingBacktestForm form, QuantFactorConfigEntity config,
                        RollingBacktestResultVO result) {
        QuantRollingBacktestRunEntity run = SmartBeanUtil.copy(result, QuantRollingBacktestRunEntity.class);
        // Results can carry an ID when reused; inserts must always use the database auto-increment value.
        run.setRunId(null);
        run.setEmployeeId(employeeId);
        run.setStrategyConfigJson(JSON.toJSONString(config));
        JSONObject parameters = (JSONObject) JSON.toJSON(form);
        parameters.put("strategyConfig", config);
        parameters.put("factorConfigFingerprint", result.getFactorConfigFingerprint());
        parameters.put("adjustmentSuggestions", result.getAdjustmentSuggestions());
        run.setParametersJson(parameters.toJSONString());
        run.setCreateTime(LocalDateTime.now());
        runDao.insert(run);
        result.setRunId(run.getRunId());

        for (RollingBacktestWindowVO item : result.getWindows()) {
            QuantRollingBacktestWindowEntity entity = SmartBeanUtil.copy(item, QuantRollingBacktestWindowEntity.class);
            entity.setRunId(run.getRunId());
            entity.setQualificationNotesJson(JSON.toJSONString(item.getQualificationNotes()));
            windowDao.insert(entity);
        }
        for (RollingBacktestSensitivityVO item : result.getSensitivities()) {
            QuantRollingBacktestSensitivityEntity entity = SmartBeanUtil.copy(item, QuantRollingBacktestSensitivityEntity.class);
            entity.setRunId(run.getRunId());
            sensitivityDao.insert(entity);
        }
        updateStrategyValidation(employeeId, form.getStrategyVersionId(), run.getRunId(), result);
    }

    private void updateStrategyValidation(Long employeeId, Long strategyVersionId, Long runId,
                                          RollingBacktestResultVO result) {
        if (strategyVersionId == null) return;
        QuantStrategyVersionEntity version = strategyVersionDao.selectById(strategyVersionId);
        if (version == null) return;
        Map<String, Object> before = snapshot(version);
        boolean ready = "READY_FOR_PAPER".equals(result.getConclusion());
        version.setValidationStatus(ready ? QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER
                : QuantStrategyVersionService.VALIDATION_FAILED);
        version.setValidationRunId(runId);
        version.setValidationTime(LocalDateTime.now());
        version.setValidationNote(result.getConclusionLabel() + "：" + result.getDescription());
        version.setUpdateTime(LocalDateTime.now());
        strategyVersionDao.updateById(version);
        governanceAuditService.syncLifecycle(employeeId, version, ready ? "PAPER" : "TESTING",
                version.getValidationNote());
        governanceAuditService.record(employeeId,
                ready ? "HISTORICAL_VALIDATION_PASSED" : "HISTORICAL_VALIDATION_FAILED",
                strategyVersionId, before, snapshot(version), version.getValidationNote());
    }

    private Map<String, Object> snapshot(QuantStrategyVersionEntity version) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("versionId", version.getVersionId());
        result.put("activeFlag", version.getActiveFlag());
        result.put("validationStatus", version.getValidationStatus());
        result.put("validationRunId", version.getValidationRunId());
        result.put("validationTime", version.getValidationTime());
        result.put("validationNote", version.getValidationNote());
        return result;
    }
}
