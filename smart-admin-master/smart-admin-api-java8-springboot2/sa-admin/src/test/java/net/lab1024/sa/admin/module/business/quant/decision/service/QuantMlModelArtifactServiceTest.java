package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuantMlModelArtifactServiceTest {

    private final QuantMlModelArtifactService service = new QuantMlModelArtifactService();

    @Test
    void validArtifactMustPreserveStrictFeatureOrderAndChecksum() {
        String artifact = artifact(validPayload());

        QuantMlModelArtifactService.ValidatedArtifact result = service.validateArtifactJson(artifact);

        assertEquals("ridge20_20260830_120000", result.getPayload().getString("model_version"));
        assertEquals(QuantRidgeInferenceEngine.FEATURE_NAMES,
                result.getPayload().getJSONArray("feature_names").toJavaList(String.class));
    }

    @Test
    void modifiedPayloadMustFailChecksumBeforeImport() {
        JSONObject root = JSON.parseObject(artifact(validPayload()));
        root.put("payload", root.getString("payload").replace("ridge20_20260830_120000", "ridge20_modified"));

        assertThrows(BusinessException.class, () -> service.validateArtifactJson(root.toJSONString()));
    }

    @Test
    void reorderedFeaturesMustBeRejectedEvenWithValidChecksum() {
        JSONObject payload = validPayload();
        JSONArray features = payload.getJSONArray("feature_names");
        Object first = features.get(0);
        features.set(0, features.get(1));
        features.set(1, first);

        assertThrows(BusinessException.class, () -> service.validateArtifactJson(artifact(payload)));
    }

    @Test
    void insufficientIndustryCoverageMustBeRejected() {
        JSONObject payload = validPayload();
        payload.getJSONObject("training").put("industry_snapshot_count", 4);

        assertThrows(BusinessException.class, () -> service.validateArtifactJson(artifact(payload)));
    }

    @Test
    void inconsistentIndustryHistoryCoverageMustBeRejected() {
        JSONObject payload = validPayload();
        payload.getJSONObject("training").put("current_master_fallback_sample_count", 9001);

        assertThrows(BusinessException.class, () -> service.validateArtifactJson(artifact(payload)));
    }

    @Test
    void recentWindowFailureMustBeRejected() {
        JSONObject payload = validPayload();
        payload.getJSONObject("validation").put("recent_passed_window_count", 1);

        assertThrows(BusinessException.class, () -> service.validateArtifactJson(artifact(payload)));
    }

    private JSONObject validPayload() {
        JSONObject payload = new JSONObject(true);
        payload.put("algorithm", "RIDGE_REGRESSION");
        payload.put("model_version", "ridge20_20260830_120000");
        payload.put("prediction_horizon_days", 20);
        JSONArray featureNames = new JSONArray();
        featureNames.addAll(QuantRidgeInferenceEngine.FEATURE_NAMES);
        payload.put("feature_names", featureNames);
        payload.put("feature_means", repeated("0"));
        payload.put("feature_scales", repeated("1"));
        payload.put("coefficients", repeated("0.01"));
        payload.put("intercept", "0");
        JSONObject training = new JSONObject();
        training.put("start_date", "2022-01-04");
        training.put("end_date", "2026-05-29");
        training.put("sample_count", 10000);
        training.put("historical_universe_scope", "LISTING_DATE_AND_STATUS_HISTORY_WHEN_AVAILABLE");
        training.put("industry_membership_scope", "EFFECTIVE_HISTORY_WITH_CURRENT_MASTER_FALLBACK");
        training.put("industry_snapshot_count", 30);
        training.put("historical_industry_sample_count", 1000);
        training.put("historical_industry_coverage_rate", "0.1");
        training.put("current_master_fallback_sample_count", 9000);
        training.put("current_master_fallback_rate", "0.9");
        JSONArray classifications = new JSONArray();
        classifications.add("证监会行业");
        classifications.add("CURRENT_MASTER");
        training.put("industry_classifications", classifications);
        payload.put("training", training);
        JSONObject validation = new JSONObject();
        validation.put("start_date", "2026-06-29");
        validation.put("end_date", "2026-08-28");
        validation.put("sample_count", 3000);
        validation.put("rank_ic", "0.03");
        validation.put("top_decile_return", "0.01");
        validation.put("directional_accuracy", "0.53");
        validation.put("complete_window_count", 6);
        validation.put("passed_window_count", 5);
        validation.put("recent_window_count", 3);
        validation.put("recent_passed_window_count", 2);
        validation.put("passed", true);
        payload.put("validation", validation);
        JSONObject calibration = new JSONObject();
        calibration.put("residual_std", "0.08");
        JSONArray bins = new JSONArray();
        JSONObject bin = new JSONObject();
        bin.put("lower", "0");
        bin.put("upper", "1000000000000");
        bin.put("confidence", "0.53");
        bins.add(bin);
        calibration.put("bins", bins);
        payload.put("calibration", calibration);
        JSONArray importance = new JSONArray();
        for (String feature : QuantRidgeInferenceEngine.FEATURE_NAMES) {
            JSONObject item = new JSONObject();
            item.put("feature", feature);
            item.put("importance", "0.09");
            importance.add(item);
        }
        payload.put("feature_importance", importance);
        return payload;
    }

    private JSONArray repeated(String value) {
        JSONArray result = new JSONArray();
        for (int i = 0; i < QuantRidgeInferenceEngine.FEATURE_NAMES.size(); i++) result.add(value);
        return result;
    }

    private String artifact(JSONObject payload) {
        String payloadText = payload.toJSONString();
        JSONObject root = new JSONObject();
        root.put("schema_version", QuantMlModelArtifactService.SCHEMA_VERSION);
        root.put("payload_sha256", sha256(payloadText));
        root.put("payload", payloadText);
        return root.toJSONString();
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte item : digest) result.append(String.format("%02x", item & 0xff));
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
