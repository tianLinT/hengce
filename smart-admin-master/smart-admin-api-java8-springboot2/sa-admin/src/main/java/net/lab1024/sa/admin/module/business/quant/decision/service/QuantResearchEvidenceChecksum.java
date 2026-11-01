package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Deterministic checksums for immutable research configuration and evidence snapshots. */
final class QuantResearchEvidenceChecksum {

    /** V2 makes nested Map serialization order-independent before hashing. */
    static final String PROTOCOL_VERSION = "QUANT_RESEARCH_EVIDENCE_SHA256_V2";

    private QuantResearchEvidenceChecksum() {
    }

    static void sealBaseline(FactorLayerValidationForm form, FactorLayerValidationResultVO result) {
        if (form == null || result == null) return;
        result.setChecksumProtocolVersion(PROTOCOL_VERSION);
        result.setConfigurationChecksum(null);
        result.setEvidenceChecksum(null);
        result.setConfigurationChecksum(configurationChecksum(form, result));
        result.setEvidenceChecksum(evidenceChecksum(result));
    }

    static Verification verifyBaseline(FactorLayerValidationForm form, FactorLayerValidationResultVO result) {
        if (form == null || result == null) return Verification.invalid("研究基线请求或结果缺失");
        if (!PROTOCOL_VERSION.equals(result.getChecksumProtocolVersion())
                || blank(result.getConfigurationChecksum())
                || blank(result.getStrategyConfigurationChecksum())
                || blank(result.getEvidenceChecksum())) {
            return Verification.invalid("旧研究基线没有不可变checksum，请重新执行当前协议验证");
        }
        String storedConfiguration = result.getConfigurationChecksum();
        String storedEvidence = result.getEvidenceChecksum();
        String actualConfiguration = configurationChecksum(form, result);
        if (!storedConfiguration.equals(actualConfiguration)) {
            return Verification.invalid("研究基线配置checksum不一致，禁止继续前向检查");
        }
        String actualEvidence = evidenceChecksum(result);
        if (!storedEvidence.equals(actualEvidence)) {
            return Verification.invalid("研究基线证据checksum不一致，禁止继续前向检查");
        }
        return Verification.valid();
    }

    static String strategyConfigurationChecksum(QuantFactorConfigEntity config) {
        return config == null ? null : sha256(join(PROTOCOL_VERSION, "STRATEGY_CONFIGURATION",
                canonicalJson(config)));
    }

    static Verification verifyStrategyConfiguration(QuantFactorConfigEntity config,
                                                    FactorLayerValidationResultVO result) {
        if (result == null || blank(result.getStrategyConfigurationChecksum())) {
            return Verification.invalid("研究基线缺少策略配置指纹");
        }
        String current = strategyConfigurationChecksum(config);
        return result.getStrategyConfigurationChecksum().equals(current)
                ? Verification.valid()
                : Verification.invalid("策略版本配置已在验证后发生变化，请重新执行当前协议验证");
    }

    static void sealForward(ResearchChampionForwardResultVO result) {
        if (result == null) return;
        result.setChecksumProtocolVersion(PROTOCOL_VERSION);
        result.setEvidenceChecksum(null);
        result.setEvidenceChecksum(forwardChecksum(result));
    }

    static Verification verifyForward(ResearchChampionForwardResultVO result) {
        if (result == null) return Verification.invalid("冻结前向证据缺失");
        if (!PROTOCOL_VERSION.equals(result.getChecksumProtocolVersion())
                || blank(result.getBaselineConfigurationChecksum())
                || blank(result.getBaselineEvidenceChecksum())
                || blank(result.getEvidenceChecksum())) {
            return Verification.invalid("旧冻结前向结果没有完整checksum，需基于新基线重新运行检查");
        }
        return result.getEvidenceChecksum().equals(forwardChecksum(result))
                ? Verification.valid()
                : Verification.invalid("冻结前向证据checksum不一致，禁止提交人工审核");
    }

    private static String configurationChecksum(FactorLayerValidationForm form,
                                                FactorLayerValidationResultVO result) {
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO challenger =
                result.getTechnicalChallengerValidation();
        FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO frozen =
                challenger == null ? null : challenger.getFixedHoldout();
        String frozenConfiguration = frozen == null ? "NO_FROZEN_CHALLENGER"
                : join(frozen.getSelectedCandidateCode(), frozen.getSelectedTopKCount(),
                frozen.getSelectedTopKIndustryCap(), frozen.getSelectedConfidenceGateCode(),
                frozen.getSelectedConfidenceThreshold());
        return sha256(join(PROTOCOL_VERSION, "BASELINE_CONFIG",
                canonicalJson(form),
                result.getMethodVersion(), result.getStrategyVersionId(),
                result.getStrategyConfigurationChecksum(), frozenConfiguration));
    }

    private static String evidenceChecksum(FactorLayerValidationResultVO result) {
        String stored = result.getEvidenceChecksum();
        result.setEvidenceChecksum(null);
        try {
            return sha256(join(PROTOCOL_VERSION, "BASELINE_EVIDENCE",
                    canonicalJson(result)));
        } finally {
            result.setEvidenceChecksum(stored);
        }
    }

    private static String forwardChecksum(ResearchChampionForwardResultVO result) {
        String stored = result.getEvidenceChecksum();
        result.setEvidenceChecksum(null);
        try {
            return sha256(join(PROTOCOL_VERSION, "FORWARD_EVIDENCE",
                    canonicalJson(result)));
        } finally {
            result.setEvidenceChecksum(stored);
        }
    }

    private static String join(Object... values) {
        StringBuilder builder = new StringBuilder();
        for (Object value : values) {
            String text = value == null ? "<NULL>" : String.valueOf(value);
            builder.append(text.length()).append(':').append(text).append('|');
        }
        return builder.toString();
    }

    /**
     * Fastjson preserves insertion order for LinkedHashMap even with MapSortField. Research evidence
     * contains nested parameter maps whose insertion order can change after a database round trip,
     * while their semantic content remains identical. Convert the full JSON tree to sorted maps so
     * checksums depend on keys and values only, never on JVM map iteration order.
     */
    private static String canonicalJson(Object value) {
        Object tree = JSON.parse(JSON.toJSONString(
                value, SerializerFeature.DisableCircularReferenceDetect));
        return JSON.toJSONString(canonicalize(tree),
                SerializerFeature.DisableCircularReferenceDetect,
                SerializerFeature.WriteBigDecimalAsPlain);
    }

    private static Object canonicalize(Object value) {
        if (value instanceof Map) {
            Map<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), canonicalize(entry.getValue()));
            }
            return sorted;
        }
        if (value instanceof Collection) {
            List<Object> items = new ArrayList<>();
            for (Object item : (Collection<?>) value) items.add(canonicalize(item));
            return items;
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) result.append(String.format("%02x", item & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前JVM不支持SHA-256", exception);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    static final class Verification {
        final boolean valid;
        final String message;

        private Verification(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }

        static Verification valid() {
            return new Verification(true, "配置与证据checksum一致");
        }

        static Verification invalid(String message) {
            return new Verification(false, message);
        }
    }
}
