package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;

/** 读取与当前策略版本、标的类型一致的最近横截面验证证据。 */
@Slf4j
@Service
public class QuantCandidateEvidenceService {

    @Resource
    private QuantFactorLayerValidationRunDao validationRunDao;

    public FactorLayerValidationResultVO latest(Long strategyVersionId, String securityType) {
        try {
            LambdaQueryWrapper<QuantFactorLayerValidationRunEntity> query =
                    new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                            .eq(QuantFactorLayerValidationRunEntity::getSecurityType, securityType)
                            .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                            .last("LIMIT 8");
            if (strategyVersionId == null) {
                query.isNull(QuantFactorLayerValidationRunEntity::getStrategyVersionId);
            } else {
                query.eq(QuantFactorLayerValidationRunEntity::getStrategyVersionId, strategyVersionId);
            }
            List<QuantFactorLayerValidationRunEntity> runs = validationRunDao.selectList(query);
            if (runs == null) return null;
            for (QuantFactorLayerValidationRunEntity run : runs) {
                if (run.getResultJson() == null || run.getResultJson().trim().isEmpty()) continue;
                FactorLayerValidationResultVO result = JSON.parseObject(
                        run.getResultJson(), FactorLayerValidationResultVO.class);
                if (result != null && "CROSS_SECTION_V2".equals(result.getMethodVersion())
                        && result.getHorizonResults() != null && !result.getHorizonResults().isEmpty()) {
                    return result;
                }
            }
        } catch (Exception e) {
            log.warn("load candidate multi-horizon evidence failed", e);
        }
        return null;
    }
}
