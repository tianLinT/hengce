package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.QuantTradingCostDefaults;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Builds the immutable parent context shared by every experiment in one validation run. */
final class QuantFactorExperimentContextFactory {

    static final String PROTOCOL_VERSION = "QUANT_FACTOR_EXPERIMENT_CONTEXT_V1";

    private QuantFactorExperimentContextFactory() {
    }

    static FactorLayerValidationResultVO.ExperimentContextVO build(
            FactorLayerValidationForm form, FactorLayerValidationResultVO result,
            LocalDate requestedStartDate, LocalDate requestedEndDate,
            LocalDate dataCutoffDate, LocalDateTime executionStartedTime,
            LocalDateTime executionCompletedTime) {
        FactorLayerValidationResultVO.ExperimentContextVO context =
                new FactorLayerValidationResultVO.ExperimentContextVO();
        context.setProtocolVersion(PROTOCOL_VERSION);
        context.setMethodVersion(result.getMethodVersion());
        context.setStrategyVersionId(result.getStrategyVersionId());
        context.setStrategyVersionName(result.getStrategyVersionName());
        context.setFactorConfigFingerprint(result.getFactorConfigFingerprint());
        context.setRequestedStartDate(requestedStartDate);
        context.setRequestedEndDate(requestedEndDate);
        context.setEffectiveStartDate(form.getStartDate());
        context.setEffectiveEndDate(form.getEndDate());
        context.setDataCutoffDate(dataCutoffDate);
        context.setExecutionStartedTime(executionStartedTime);
        context.setExecutionCompletedTime(executionCompletedTime);
        context.setExecutionDurationMillis(durationMillis(executionStartedTime, executionCompletedTime));
        context.setGeneratedTime(executionCompletedTime);
        context.getExperimentTypes().addAll(Arrays.asList(
                "FACTOR_LAYER", "FACTOR_DIRECTION", "FACTOR_DISTRIBUTION",
                "FACTOR_CORRELATION", "GROUP_STABILITY"));
        if (Boolean.TRUE.equals(form.getSensitivityEnabled())) context.getExperimentTypes().add("PARAMETER_SENSITIVITY");
        if (result.getWalkForwardValidation() != null) {
            context.getExperimentTypes().add("WALK_FORWARD");
            if (result.getWalkForwardValidation().getFactorAblations() != null
                    && !result.getWalkForwardValidation().getFactorAblations().isEmpty()) {
                context.getExperimentTypes().add("FACTOR_ABLATION");
            }
        }
        if (result.getTechnicalChallengerValidation() != null) context.getExperimentTypes().add("TECHNICAL_CHALLENGER");
        context.setParameterSnapshot(parameters(form));
        return context;
    }

    private static Long durationMillis(LocalDateTime started, LocalDateTime completed) {
        if (started == null || completed == null || completed.isBefore(started)) return null;
        return ChronoUnit.MILLIS.between(started, completed);
    }

    private static Map<String, Object> parameters(FactorLayerValidationForm form) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("securityType", form.getSecurityType());
        parameters.put("strategyVersionId", form.getStrategyVersionId());
        parameters.put("adjustType", form.getAdjustType());
        parameters.put("sampleLimit", form.getSampleLimit());
        parameters.put("holdingDays", form.getHoldingDays());
        parameters.put("horizons", form.getHorizons() == null ? null : new ArrayList<>(form.getHorizons()));
        parameters.put("benchmarkCode", form.getBenchmarkCode());
        parameters.put("roundTripCostRate", form.getRoundTripCostRate());
        parameters.put("costModelCode", QuantTradingCostDefaults.MODEL_CODE);
        parameters.put("minimumCommissionIncluded", false);
        parameters.put("layerCount", form.getLayerCount());
        parameters.put("sensitivityEnabled", form.getSensitivityEnabled());
        parameters.put("sensitivityStep", form.getSensitivityStep());
        parameters.put("walkForwardEnabled", form.getWalkForwardEnabled());
        parameters.put("walkForwardTrainingDays", form.getWalkForwardTrainingDays());
        parameters.put("walkForwardValidationDays", form.getWalkForwardValidationDays());
        parameters.put("walkForwardStepDays", form.getWalkForwardStepDays());
        parameters.put("walkForwardMaxWindows", form.getWalkForwardMaxWindows());
        parameters.put("walkForwardWeightStep", form.getWalkForwardWeightStep());
        return parameters;
    }
}
