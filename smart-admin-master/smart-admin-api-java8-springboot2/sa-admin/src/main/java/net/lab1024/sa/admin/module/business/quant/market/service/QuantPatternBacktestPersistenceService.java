package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestEventDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestWindowDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestEventEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestWindowEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestEventVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestWindowVO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/** 在独立短事务中保存形态回测运行、事件和滚动窗口。 */
@Service
public class QuantPatternBacktestPersistenceService {

    @Resource private QuantPatternBacktestRunDao runDao;
    @Resource private QuantPatternBacktestEventDao eventDao;
    @Resource private QuantPatternBacktestWindowDao windowDao;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void persist(Long employeeId, QuantPatternBacktestForm form,
            QuantPatternBacktestResultVO result) {
        QuantPatternBacktestRunEntity run =
                SmartBeanUtil.copy(result, QuantPatternBacktestRunEntity.class);
        run.setRunId(null);
        run.setEmployeeId(employeeId);
        run.setTrainingBars(form.getTrainingBars());
        run.setValidationBars(form.getValidationBars());
        run.setStepBars(form.getStepBars());
        run.setMaxWindows(form.getMaxWindows());
        run.setParametersJson(JSON.toJSONString(form));
        run.setCreateTime(LocalDateTime.now());
        runDao.insert(run);
        result.setRunId(run.getRunId());

        for (QuantPatternBacktestEventVO item : result.getEvents()) {
            QuantPatternBacktestEventEntity entity =
                    SmartBeanUtil.copy(item, QuantPatternBacktestEventEntity.class);
            entity.setEventId(null);
            entity.setRunId(run.getRunId());
            eventDao.insert(entity);
        }
        for (QuantPatternBacktestWindowVO item : result.getWindows()) {
            QuantPatternBacktestWindowEntity entity =
                    SmartBeanUtil.copy(item, QuantPatternBacktestWindowEntity.class);
            entity.setWindowId(null);
            entity.setRunId(run.getRunId());
            entity.setQualificationNotesJson(JSON.toJSONString(item.getQualificationNotes()));
            windowDao.insert(entity);
        }
    }
}