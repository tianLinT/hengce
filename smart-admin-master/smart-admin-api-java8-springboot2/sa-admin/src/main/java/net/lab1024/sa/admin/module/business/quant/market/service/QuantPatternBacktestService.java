package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

/** 查询本地历史K线、执行形态时点回测并保存验证证据。 */
@Service
public class QuantPatternBacktestService {

    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantMarketService marketService;
    @Resource private QuantPatternStrategyVersionService patternStrategyVersionService;
    @Resource private QuantPatternBacktestPersistenceService persistenceService;
    @Resource private QuantDataQualityService dataQualityService;

    private final QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine();

    public ResponseDTO<QuantPatternBacktestResultVO> run(QuantPatternBacktestForm form) {
        return execute(form, patternStrategyVersionService.effectiveConfig(), null);
    }

    /** 使用指定草稿参数执行回测，并把结果作为该草稿的发布证据。 */
    public ResponseDTO<QuantPatternBacktestResultVO> runVersion(
            QuantPatternBacktestForm form, Long versionId) {
        ResponseDTO<QuantPatternStrategyConfig> configResponse =
                patternStrategyVersionService.draftConfig(versionId);
        if (!Boolean.TRUE.equals(configResponse.getOk())) {
            return ResponseDTO.error(configResponse);
        }
        return execute(form, configResponse.getData(), versionId);
    }

    private ResponseDTO<QuantPatternBacktestResultVO> execute(QuantPatternBacktestForm form,
            QuantPatternStrategyConfig patternStrategyConfig, Long versionId) {
        LocalDate completedEndDate = completedBacktestEndDate(form.getEndDate());
        if (form.getStartDate().isAfter(completedEndDate)) {
            return ResponseDTO.userErrorParam("回测开始日期不能晚于已完成正式日K截止日" + completedEndDate);
        }
        Long employeeId = currentEmployeeId();
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        List<QuantDailyQuoteEntity> dailyBars = dailyQuoteDao.selectList(
                new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                        .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                        .eq(QuantDailyQuoteEntity::getAdjustType, form.getAdjustType())
                        .le(QuantDailyQuoteEntity::getTradeDate, completedEndDate)
                        .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                        .last("LIMIT 1500"));
        Collections.reverse(dailyBars);
        if (dailyBars.size() < 60) {
            return ResponseDTO.userErrorParam("本地历史日K不足60根，请先同步完整日K");
        }

        QuantPatternBacktestForm safeForm = copyWithCompletedEndDate(form, completedEndDate);
        List<QuantDailyQuoteEntity> periodBars =
                QuantPatternAnalysisService.aggregate(dailyBars, safeForm.getPeriod());
        QuantPatternBacktestResultVO result =
                engine.run(periodBars, dailyBars, safeForm, patternStrategyConfig);
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        persistenceService.persist(employeeId, safeForm, result);
        if (versionId != null) {
            patternStrategyVersionService.recordValidation(versionId, result);
        }
        return ResponseDTO.ok(result);
    }

    private LocalDate completedBacktestEndDate(LocalDate requestedEnd) {
        LocalDate cutoffDate = dataQualityService.completedDailyKCutoffDate();
        if (requestedEnd == null || requestedEnd.isAfter(cutoffDate)) return cutoffDate;
        return requestedEnd;
    }

    private QuantPatternBacktestForm copyWithCompletedEndDate(QuantPatternBacktestForm source, LocalDate completedEndDate) {
        QuantPatternBacktestForm target = new QuantPatternBacktestForm();
        target.setSecurityId(source.getSecurityId());
        target.setAdjustType(source.getAdjustType());
        target.setPeriod(source.getPeriod());
        target.setStartDate(source.getStartDate());
        target.setEndDate(completedEndDate);
        target.setForwardBars(source.getForwardBars());
        target.setMinConfidence(source.getMinConfidence());
        target.setTrainingBars(source.getTrainingBars());
        target.setValidationBars(source.getValidationBars());
        target.setStepBars(source.getStepBars());
        target.setMaxWindows(source.getMaxWindows());
        return target;
    }
    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}