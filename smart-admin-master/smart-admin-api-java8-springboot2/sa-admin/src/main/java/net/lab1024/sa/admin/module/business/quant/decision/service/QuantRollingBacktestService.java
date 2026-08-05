package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestSensitivityDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestWindowDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestSensitivityEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestWindowEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.RollingBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestSensitivityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StrategyAdjustmentSuggestionVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class QuantRollingBacktestService {

    @Resource private QuantPortfolioBacktestService portfolioBacktestService;
    @Resource private QuantRollingBacktestRunDao runDao;
    @Resource private QuantRollingBacktestWindowDao windowDao;
    @Resource private QuantRollingBacktestSensitivityDao sensitivityDao;
    @Resource private QuantStrategyVersionDao strategyVersionDao;

    private final QuantRollingBacktestEngine rollingEngine = new QuantRollingBacktestEngine();
    private final QuantRollingStrategyTuningEngine tuningEngine = new QuantRollingStrategyTuningEngine();

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<RollingBacktestResultVO> run(RollingBacktestForm form) {
        String validation = validate(form);
        if (validation != null) return ResponseDTO.userErrorParam(validation);
        try {
            QuantPortfolioBacktestService.PreparedBacktest prepared = portfolioBacktestService.prepare(form);
            List<QuantRollingBacktestEngine.WindowRange> ranges = rollingEngine.buildWindows(form.getStartDate(), form.getEndDate(),
                    form.getTrainingMonths(), form.getValidationMonths(), form.getStepMonths(), form.getMaxWindows());
            if (ranges.size() < 3) return ResponseDTO.userErrorParam("当前日期范围只能生成" + ranges.size() + "个完整窗口，至少需要3个");

            RollingBacktestResultVO result = initializeResult(form, prepared);
            QuantFactorConfigEntity baseConfig = copyConfig(prepared.getConfig());
            for (QuantRollingBacktestEngine.WindowRange range : ranges) {
                PortfolioBacktestResultVO training = execute(prepared, form, baseConfig, range.getTrainingStart(), range.getTrainingEnd());
                PortfolioBacktestResultVO validationResult = execute(prepared, form, baseConfig, range.getValidationStart(), range.getValidationEnd());
                result.getWindows().add(rollingEngine.evaluateWindow(range, training, validationResult));
            }

            RollingBacktestSensitivityVO base = sensitivity("BASE", "原始参数", baseConfig.getBuyScore(), result.getWindows());
            result.getSensitivities().add(base);
            List<BigDecimal> perturbedAverages = new ArrayList<>();
            addSensitivity(result, prepared, form, ranges, baseConfig, -form.getSensitivityScoreStep(), "LOOSE", "买入阈值下调", perturbedAverages);
            addSensitivity(result, prepared, form, ranges, baseConfig, form.getSensitivityScoreStep(), "STRICT", "买入阈值上调", perturbedAverages);
            boolean sensitivityRisk = rollingEngine.sensitivityRisk(base.getAverageReturnPct(), perturbedAverages);
            result.setSensitivityRisk(sensitivityRisk);
            for (RollingBacktestSensitivityVO item : result.getSensitivities()) item.setSensitiveFlag(sensitivityRisk);
            rollingEngine.summarize(result);
            addAdjustmentSuggestions(result, prepared, form, ranges, baseConfig);
            persist(prepared.getEmployeeId(), form, prepared.getConfig(), result);
            return ResponseDTO.ok(result);
        } catch (IllegalArgumentException | BusinessException ex) {
            return ResponseDTO.userErrorParam(ex.getMessage());
        }
    }

    public ResponseDTO<List<QuantRollingBacktestRunEntity>> history(int limit) {
        int actual = Math.max(1, Math.min(limit, 50));
        return ResponseDTO.ok(runDao.selectList(new LambdaQueryWrapper<QuantRollingBacktestRunEntity>()
                .eq(QuantRollingBacktestRunEntity::getEmployeeId, currentEmployeeId())
                .orderByDesc(QuantRollingBacktestRunEntity::getRunId).last("LIMIT " + actual)));
    }

    public ResponseDTO<RollingBacktestResultVO> detail(Long runId) {
        QuantRollingBacktestRunEntity run = runDao.selectOne(new LambdaQueryWrapper<QuantRollingBacktestRunEntity>()
                .eq(QuantRollingBacktestRunEntity::getRunId, runId)
                .eq(QuantRollingBacktestRunEntity::getEmployeeId, currentEmployeeId()).last("LIMIT 1"));
        if (run == null) return ResponseDTO.userErrorParam("滚动验证记录不存在");
        RollingBacktestResultVO result = SmartBeanUtil.copy(run, RollingBacktestResultVO.class);
        result.setBenchmarkName(benchmarkName(run.getBenchmarkCode()));
        for (QuantRollingBacktestWindowEntity entity : windowDao.selectList(new LambdaQueryWrapper<QuantRollingBacktestWindowEntity>()
                .eq(QuantRollingBacktestWindowEntity::getRunId, runId).orderByAsc(QuantRollingBacktestWindowEntity::getSequenceNo))) {
            RollingBacktestWindowVO window = SmartBeanUtil.copy(entity, RollingBacktestWindowVO.class);
            if (entity.getQualificationNotesJson() != null) {
                window.setQualificationNotes(JSON.parseObject(entity.getQualificationNotesJson(), new TypeReference<List<String>>() {}));
            }
            result.getWindows().add(window);
        }
        for (QuantRollingBacktestSensitivityEntity entity : sensitivityDao.selectList(new LambdaQueryWrapper<QuantRollingBacktestSensitivityEntity>()
                .eq(QuantRollingBacktestSensitivityEntity::getRunId, runId).orderByAsc(QuantRollingBacktestSensitivityEntity::getSensitivityId))) {
            result.getSensitivities().add(SmartBeanUtil.copy(entity, RollingBacktestSensitivityVO.class));
        }
        restoreAdjustmentSuggestions(run.getParametersJson(), result);
        return ResponseDTO.ok(result);
    }

    private String validate(RollingBacktestForm form) {
        if (form.getStrategyVersionId() == null) return "滚动验证必须选择已保存的策略版本，确保验证证据可追溯";
        if (form.getStartDate() == null || form.getEndDate() == null) return "滚动验证必须设置完整起止日期";
        if (form.getStartDate().isAfter(form.getEndDate())) return "开始日期不能晚于结束日期";
        if (form.getStepMonths() < form.getValidationMonths()) return "滚动步长不能小于验证长度，避免验证窗口重叠";
        if (form.getMaxSinglePositionPct().compareTo(form.getMaxTotalPositionPct()) > 0) return "单只仓位上限不能大于总仓位上限";
        return null;
    }

    private RollingBacktestResultVO initializeResult(RollingBacktestForm form, QuantPortfolioBacktestService.PreparedBacktest prepared) {
        RollingBacktestResultVO result = new RollingBacktestResultVO();
        result.setStrategyVersionId(form.getStrategyVersionId()); result.setStrategyVersionName(prepared.getStrategyVersionName());
        result.setPoolDescription(prepared.getPoolDescription()); result.setSecurityCount(prepared.getSecurityCount());
        result.setBenchmarkCode(form.getBenchmarkCode()); result.setBenchmarkName(benchmarkName(form.getBenchmarkCode()));
        result.setStartDate(form.getStartDate()); result.setEndDate(form.getEndDate()); result.setDataCutoffDate(prepared.getDataCutoffDate());
        result.setTrainingMonths(form.getTrainingMonths()); result.setValidationMonths(form.getValidationMonths()); result.setStepMonths(form.getStepMonths());
        result.setSurvivorBiasNote("股票池来自当前上市且质量完整的标的，仍可能存在幸存者偏差；本结果不声称已消除该偏差。");
        return result;
    }

    private PortfolioBacktestResultVO execute(QuantPortfolioBacktestService.PreparedBacktest prepared, RollingBacktestForm source,
                                              QuantFactorConfigEntity config, java.time.LocalDate start, java.time.LocalDate end) {
        PortfolioBacktestForm target = copyForm(source, start, end);
        return portfolioBacktestService.executePrepared(prepared, target, config);
    }

    private void addSensitivity(RollingBacktestResultVO result, QuantPortfolioBacktestService.PreparedBacktest prepared,
                                RollingBacktestForm form, List<QuantRollingBacktestEngine.WindowRange> ranges,
                                QuantFactorConfigEntity baseConfig, int delta, String code, String label,
                                List<BigDecimal> averages) {
        QuantFactorConfigEntity config = copyConfig(baseConfig);
        int score = Math.max(config.getHoldScore() + 1, Math.min(100, config.getBuyScore() + delta));
        config.setBuyScore(score);
        List<RollingBacktestWindowVO> windows = new ArrayList<>();
        for (QuantRollingBacktestEngine.WindowRange range : ranges) {
            PortfolioBacktestResultVO validation = execute(prepared, form, config, range.getValidationStart(), range.getValidationEnd());
            windows.add(rollingEngine.evaluateWindow(range, validation, validation));
        }
        RollingBacktestSensitivityVO sensitivity = sensitivity(code, label, score, windows);
        sensitivity.setNote("仅将买入阈值从" + baseConfig.getBuyScore() + "调整为" + score + "，其余策略与交易参数保持不变");
        result.getSensitivities().add(sensitivity); averages.add(sensitivity.getAverageReturnPct());
    }

    private RollingBacktestSensitivityVO sensitivity(String code, String label, Integer buyScore,
                                                       List<RollingBacktestWindowVO> windows) {
        RollingBacktestSensitivityVO result = new RollingBacktestSensitivityVO();
        result.setScenarioCode(code); result.setScenarioLabel(label); result.setBuyScore(buyScore);
        BigDecimal returns = BigDecimal.ZERO, drawdowns = BigDecimal.ZERO;
        int profitable = 0, qualified = 0;
        for (RollingBacktestWindowVO window : windows) {
            returns = returns.add(value(window.getValidationReturnPct())); drawdowns = drawdowns.add(value(window.getMaxDrawdownPct()));
            if (value(window.getValidationReturnPct()).signum() > 0) profitable++;
            if (Boolean.TRUE.equals(window.getQualified())) qualified++;
        }
        int count = windows.size();
        result.setAverageReturnPct(average(returns, count)); result.setAverageMaxDrawdownPct(average(drawdowns, count));
        result.setProfitableWindowCount(profitable); result.setQualifiedWindowCount(qualified); result.setSensitiveFlag(false);
        if ("BASE".equals(code)) result.setNote("运行时保存的固定策略版本参数");
        return result;
    }

    private void addAdjustmentSuggestions(RollingBacktestResultVO result,
                                          QuantPortfolioBacktestService.PreparedBacktest prepared,
                                          RollingBacktestForm form,
                                          List<QuantRollingBacktestEngine.WindowRange> ranges,
                                          QuantFactorConfigEntity baseConfig) {
        if ("READY_FOR_PAPER".equals(result.getConclusion())) return;
        for (QuantRollingStrategyTuningEngine.Candidate candidate : tuningEngine.generateCandidates(result, baseConfig)) {
            StrategyAdjustmentSuggestionVO suggestion = new StrategyAdjustmentSuggestionVO();
            suggestion.setIssue(candidate.getIssue()); suggestion.setReason(candidate.getReason());
            suggestion.setExpectedEffect(candidate.getExpectedEffect()); suggestion.setAdjustments(candidate.getAdjustments());
            suggestion.setProposedConfig(candidate.getProposedConfig());
            if (candidate.getProposedConfig() == null) {
                suggestion.setApplicable(false); suggestion.setValidated(false);
                suggestion.setValidationScoreImprovement(BigDecimal.ZERO);
                suggestion.setValidationSummary("未执行参数复算：应先解决窗口或基准数据不足，避免用调参掩盖数据问题");
            } else {
                List<RollingBacktestWindowVO> proposedWindows = evaluateCandidate(prepared, form, ranges, candidate.getProposedConfig());
                QuantRollingStrategyTuningEngine.Assessment assessment = tuningEngine.assess(candidate, result.getWindows(), proposedWindows);
                suggestion.setApplicable(assessment.isAccepted()); suggestion.setValidated(true);
                suggestion.setValidationScoreImprovement(assessment.getScoreImprovement());
                suggestion.setValidationSummary(assessment.getSummary());
            }
            result.getAdjustmentSuggestions().add(suggestion);
        }
    }

    private List<RollingBacktestWindowVO> evaluateCandidate(QuantPortfolioBacktestService.PreparedBacktest prepared,
                                                            RollingBacktestForm form,
                                                            List<QuantRollingBacktestEngine.WindowRange> ranges,
                                                            QuantFactorConfigEntity config) {
        List<RollingBacktestWindowVO> windows = new ArrayList<>();
        for (QuantRollingBacktestEngine.WindowRange range : ranges) {
            PortfolioBacktestResultVO validation = execute(prepared, form, config,
                    range.getValidationStart(), range.getValidationEnd());
            windows.add(rollingEngine.evaluateWindow(range, validation, validation));
        }
        return windows;
    }

    private PortfolioBacktestForm copyForm(RollingBacktestForm source, java.time.LocalDate start, java.time.LocalDate end) {
        PortfolioBacktestForm target = new PortfolioBacktestForm();
        target.setStartDate(start); target.setEndDate(end); target.setInitialCapital(source.getInitialCapital());
        target.setMaxTotalPositionPct(source.getMaxTotalPositionPct()); target.setMaxSinglePositionPct(source.getMaxSinglePositionPct());
        target.setRiskBudgetPct(source.getRiskBudgetPct()); target.setCommissionRate(source.getCommissionRate());
        target.setMinimumCommission(source.getMinimumCommission()); target.setStampDutyRate(source.getStampDutyRate());
        target.setTransferFeeRate(source.getTransferFeeRate()); target.setSlippageRate(source.getSlippageRate());
        target.setStrategyVersionId(source.getStrategyVersionId()); target.setSecurityType(source.getSecurityType()); target.setLimit(source.getLimit());
        target.setPoolType(source.getPoolType()); target.setWatchlistGroupId(source.getWatchlistGroupId());
        target.setMaxPositions(source.getMaxPositions()); target.setBenchmarkCode(source.getBenchmarkCode()); return target;
    }

    private QuantFactorConfigEntity copyConfig(QuantFactorConfigEntity source) {
        return SmartBeanUtil.copy(source, QuantFactorConfigEntity.class);
    }

    private void persist(Long employeeId, RollingBacktestForm form, QuantFactorConfigEntity config, RollingBacktestResultVO result) {
        QuantRollingBacktestRunEntity run = SmartBeanUtil.copy(result, QuantRollingBacktestRunEntity.class);
        run.setEmployeeId(employeeId); run.setStrategyConfigJson(JSON.toJSONString(config));
        JSONObject parameters = (JSONObject) JSON.toJSON(form);
        parameters.put("adjustmentSuggestions", result.getAdjustmentSuggestions());
        run.setParametersJson(parameters.toJSONString()); run.setCreateTime(LocalDateTime.now()); runDao.insert(run); result.setRunId(run.getRunId());
        for (RollingBacktestWindowVO item : result.getWindows()) {
            QuantRollingBacktestWindowEntity entity = SmartBeanUtil.copy(item, QuantRollingBacktestWindowEntity.class);
            entity.setRunId(run.getRunId()); entity.setQualificationNotesJson(JSON.toJSONString(item.getQualificationNotes())); windowDao.insert(entity);
        }
        for (RollingBacktestSensitivityVO item : result.getSensitivities()) {
            QuantRollingBacktestSensitivityEntity entity = SmartBeanUtil.copy(item, QuantRollingBacktestSensitivityEntity.class);
            entity.setRunId(run.getRunId()); sensitivityDao.insert(entity);
        }
        updateStrategyValidation(form.getStrategyVersionId(), run.getRunId(), result);
    }

    private void restoreAdjustmentSuggestions(String parametersJson, RollingBacktestResultVO result) {
        if (parametersJson == null || parametersJson.trim().isEmpty()) return;
        try {
            JSONObject parameters = JSON.parseObject(parametersJson);
            String suggestions = parameters.getString("adjustmentSuggestions");
            if (suggestions != null) {
                result.setAdjustmentSuggestions(JSON.parseObject(suggestions,
                        new TypeReference<List<StrategyAdjustmentSuggestionVO>>() {}));
            }
        } catch (Exception ignored) {
            // Older records contain only the rolling form snapshot and intentionally have no suggestions.
        }
    }

    /** 滚动验证是策略版本进入模拟盘的证据，结论自动回写，禁止依赖人工口头判断。 */
    private void updateStrategyValidation(Long strategyVersionId, Long runId, RollingBacktestResultVO result) {
        if (strategyVersionId == null) return;
        QuantStrategyVersionEntity version = strategyVersionDao.selectById(strategyVersionId);
        if (version == null) return;
        boolean ready = "READY_FOR_PAPER".equals(result.getConclusion());
        version.setValidationStatus(ready ? QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER
                : QuantStrategyVersionService.VALIDATION_FAILED);
        version.setValidationRunId(runId);
        version.setValidationTime(LocalDateTime.now());
        version.setValidationNote(result.getConclusionLabel() + "：" + result.getDescription());
        version.setUpdateTime(LocalDateTime.now());
        strategyVersionDao.updateById(version);
    }

    private BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private String benchmarkName(String code) { return "000905.SH".equals(code) ? "中证500" : "沪深300"; }
    private Long currentEmployeeId() {
        Long id = AdminRequestUtil.getRequestUserId(); if (id == null) throw new BusinessException("无法获取当前登录用户"); return id;
    }
}
