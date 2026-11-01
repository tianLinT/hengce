package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantResearchEvidenceChecksumTest {

    @Test
    void baselineChecksumMustDetectRequestAndEvidenceChanges() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        form.setHoldingDays(20);
        FactorLayerValidationResultVO result = baseline();
        result.setStrategyConfigurationChecksum(
                QuantResearchEvidenceChecksum.strategyConfigurationChecksum(strategyConfig(20)));

        QuantResearchEvidenceChecksum.sealBaseline(form, result);

        assertTrue(QuantResearchEvidenceChecksum.verifyBaseline(form, result).valid);
        FactorLayerValidationResultVO restored = JSON.parseObject(
                JSON.toJSONString(result), FactorLayerValidationResultVO.class);
        assertTrue(QuantResearchEvidenceChecksum.verifyBaseline(form, restored).valid);
        result.getExperimentContext().setDataCutoffDate(LocalDate.of(2026, 10, 26));
        assertFalse(QuantResearchEvidenceChecksum.verifyBaseline(form, result).valid);
        result.getExperimentContext().setDataCutoffDate(LocalDate.of(2026, 10, 27));
        result.setConclusion("TAMPERED");
        assertFalse(QuantResearchEvidenceChecksum.verifyBaseline(form, result).valid);
        result.setConclusion("READY_FOR_FORWARD");
        form.setHoldingDays(10);
        assertFalse(QuantResearchEvidenceChecksum.verifyBaseline(form, result).valid);
    }

    @Test
    void strategyConfigurationChecksumMustDetectPostValidationChanges() {
        FactorLayerValidationResultVO result = baseline();
        result.setStrategyConfigurationChecksum(
                QuantResearchEvidenceChecksum.strategyConfigurationChecksum(strategyConfig(20)));

        assertTrue(QuantResearchEvidenceChecksum.verifyStrategyConfiguration(
                strategyConfig(20), result).valid);
        assertFalse(QuantResearchEvidenceChecksum.verifyStrategyConfiguration(
                strategyConfig(35), result).valid);
    }

    @Test
    void forwardChecksumMustDetectReviewEvidenceChanges() {
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setBaselineValidationRunId(31L);
        result.setStrategyVersionId(7L);
        result.setBaselineConfigurationChecksum("configuration");
        result.setBaselineEvidenceChecksum("evidence");
        result.setCheckpointStatus("CHECKPOINT_60_REVIEW");

        QuantResearchEvidenceChecksum.sealForward(result);

        assertTrue(QuantResearchEvidenceChecksum.verifyForward(result).valid);
        result.setStrategyVersionId(8L);
        assertFalse(QuantResearchEvidenceChecksum.verifyForward(result).valid);
        result.setStrategyVersionId(7L);
        result.setCheckpointStatus("CHECKPOINT_20_POSITIVE");
        assertFalse(QuantResearchEvidenceChecksum.verifyForward(result).valid);
    }

    @Test
    void baselineChecksumMustIgnoreNestedMapInsertionOrder() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        FactorLayerValidationResultVO result = baseline();
        result.setStrategyConfigurationChecksum(
                QuantResearchEvidenceChecksum.strategyConfigurationChecksum(strategyConfig(20)));
        Map<String, Object> firstOrder = new LinkedHashMap<>();
        firstOrder.put("strategyVersionId", 7L);
        firstOrder.put("securityType", "STOCK");
        firstOrder.put("horizons", java.util.Arrays.asList(5, 10, 20));
        result.getExperimentContext().setParameterSnapshot(firstOrder);
        QuantResearchEvidenceChecksum.sealBaseline(form, result);

        FactorLayerValidationResultVO restored = JSON.parseObject(
                JSON.toJSONString(result), FactorLayerValidationResultVO.class);
        Map<String, Object> reversedOrder = new LinkedHashMap<>();
        reversedOrder.put("horizons", java.util.Arrays.asList(5, 10, 20));
        reversedOrder.put("securityType", "STOCK");
        reversedOrder.put("strategyVersionId", 7L);
        restored.getExperimentContext().setParameterSnapshot(reversedOrder);

        assertTrue(QuantResearchEvidenceChecksum.verifyBaseline(form, restored).valid);
    }

    private FactorLayerValidationResultVO baseline() {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion(QuantFactorLayerValidationService.METHOD_VERSION);
        result.setStrategyVersionId(7L);
        result.setEndDate(LocalDate.of(2026, 10, 27));
        result.setConclusion("READY_FOR_FORWARD");
        FactorLayerValidationResultVO.ExperimentContextVO context =
                new FactorLayerValidationResultVO.ExperimentContextVO();
        context.setProtocolVersion(QuantFactorExperimentContextFactory.PROTOCOL_VERSION);
        context.setMethodVersion(QuantFactorLayerValidationService.METHOD_VERSION);
        context.setStrategyVersionId(7L);
        context.setDataCutoffDate(LocalDate.of(2026, 10, 27));
        context.setGeneratedTime(LocalDateTime.of(2026, 10, 29, 15, 0));
        result.setExperimentContext(context);
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO challenger =
                new FactorLayerValidationResultVO.TechnicalChallengerValidationVO();
        FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO frozen =
                new FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO();
        frozen.setSelectedCandidateCode(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY);
        frozen.setSelectedTopKCount(10);
        frozen.setSelectedTopKIndustryCap(2);
        frozen.setSelectedConfidenceGateCode("ALL_DATES");
        challenger.setFixedHoldout(frozen);
        result.setTechnicalChallengerValidation(challenger);
        return result;
    }

    private QuantFactorConfigEntity strategyConfig(int trendWeight) {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setConfigId(1);
        config.setTrendWeight(trendWeight);
        config.setMomentumWeight(20);
        config.setVolumeWeight(20);
        config.setRiskWeight(15);
        config.setStabilityWeight(15);
        config.setFundamentalWeight(10);
        config.setBuyScore(70);
        config.setHoldScore(55);
        config.setSellScore(40);
        return config;
    }
}
