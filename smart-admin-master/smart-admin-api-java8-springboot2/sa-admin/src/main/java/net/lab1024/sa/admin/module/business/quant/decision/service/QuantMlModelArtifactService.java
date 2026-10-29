package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantMlModelVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantMlModelVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantMlModelVersionVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 校验、保存和查询离线训练模型制品。 */
@Slf4j
@Service
public class QuantMlModelArtifactService {

    static final String SCHEMA_VERSION = "hengce.quant.ml-artifact.v1";
    static final String ALGORITHM = "RIDGE_REGRESSION";
    private static final int MAX_ARTIFACT_BYTES = 2 * 1024 * 1024;
    private static final int MIN_INDUSTRY_COUNT = 20;
    private static final int MIN_COMPLETE_WINDOWS = 3;
    private static final Pattern VERSION_PATTERN = Pattern.compile("[A-Za-z0-9._-]{3,64}");

    @Resource
    private QuantMlModelVersionDao modelVersionDao;

    public QuantMlModelVersionVO importArtifact(MultipartFile file, Long employeeId) {
        if (file == null || file.isEmpty()) throw new BusinessException("请选择模型制品JSON文件");
        if (file.getSize() > MAX_ARTIFACT_BYTES) throw new BusinessException("模型制品不能超过2MB");
        try {
            String artifactJson = new String(file.getBytes(), StandardCharsets.UTF_8);
            ValidatedArtifact artifact = validateArtifactJson(artifactJson);
            String version = artifact.payload.getString("model_version");
            if (modelVersionDao.selectByVersion(version) != null) {
                throw new BusinessException("模型版本已存在：" + version);
            }
            QuantMlModelVersionEntity entity = toEntity(artifact, file.getOriginalFilename(), employeeId);
            modelVersionDao.insert(entity);
            return toVO(entity);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("import quant ml artifact failed", e);
            throw new BusinessException("模型制品导入失败：" + StringUtils.defaultIfBlank(e.getMessage(), "文件格式无效"));
        }
    }

    public List<QuantMlModelVersionVO> list() {
        try {
            List<QuantMlModelVersionEntity> rows = modelVersionDao.selectRecent();
            if (rows == null) return Collections.emptyList();
            return rows.stream().map(this::toVO).collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("list quant ml model versions failed", e);
            return Collections.emptyList();
        }
    }

    ValidatedArtifact validateArtifactJson(String artifactJson) {
        JSONObject root;
        try {
            root = JSON.parseObject(artifactJson);
        } catch (Exception e) {
            throw new BusinessException("模型制品不是有效JSON");
        }
        if (root == null || !SCHEMA_VERSION.equals(root.getString("schema_version"))) {
            throw new BusinessException("不支持的模型制品schema_version");
        }
        String payloadText = root.getString("payload");
        String expectedSha256 = StringUtils.lowerCase(root.getString("payload_sha256"));
        if (StringUtils.isBlank(payloadText) || !sha256(payloadText).equals(expectedSha256)) {
            throw new BusinessException("模型制品校验和不匹配，文件可能已损坏或被修改");
        }
        JSONObject payload;
        try {
            payload = JSON.parseObject(payloadText);
        } catch (Exception e) {
            throw new BusinessException("模型payload不是有效JSON");
        }
        validatePayload(payload);
        return new ValidatedArtifact(payload, expectedSha256);
    }

    private void validatePayload(JSONObject payload) {
        String version = payload.getString("model_version");
        if (StringUtils.isBlank(version) || !VERSION_PATTERN.matcher(version).matches()) {
            throw new BusinessException("model_version只能包含字母、数字、点、横线和下划线，长度3-64");
        }
        if (!ALGORITHM.equals(payload.getString("algorithm"))) {
            throw new BusinessException("首版只允许RIDGE_REGRESSION挑战者模型");
        }
        if (!Integer.valueOf(20).equals(payload.getInteger("prediction_horizon_days"))) {
            throw new BusinessException("首版挑战者模型预测周期必须为20个交易日");
        }
        List<String> features = strings(payload.getJSONArray("feature_names"));
        if (!QuantRidgeInferenceEngine.FEATURE_NAMES.equals(features)) {
            throw new BusinessException("特征名称或顺序与线上推理实现不一致");
        }
        validateVector(payload.getJSONArray("feature_means"), "feature_means", features.size(), false);
        validateVector(payload.getJSONArray("feature_scales"), "feature_scales", features.size(), true);
        validateVector(payload.getJSONArray("coefficients"), "coefficients", features.size(), false);
        decimal(payload, "intercept", false);
        JSONObject training = requiredObject(payload, "training");
        JSONObject validation = requiredObject(payload, "validation");
        JSONObject calibration = requiredObject(payload, "calibration");
        LocalDate trainingStart = requiredDate(training, "start_date");
        LocalDate trainingEnd = requiredDate(training, "end_date");
        if (trainingStart.isAfter(trainingEnd)) throw new BusinessException("训练区间起止日期无效");
        int trainingSampleCount = requiredPositiveInt(training, "sample_count");
        if (!"LISTING_DATE_AND_STATUS_HISTORY_WHEN_AVAILABLE".equals(
                training.getString("historical_universe_scope"))) {
            throw new BusinessException("训练制品缺少历史股票池口径");
        }
        if (!"EFFECTIVE_HISTORY_WITH_CURRENT_MASTER_FALLBACK".equals(
                training.getString("industry_membership_scope"))) {
            throw new BusinessException("训练制品必须明确使用时点行业历史及当前主表降级口径");
        }
        int industryCount = requiredPositiveInt(training, "industry_snapshot_count");
        if (industryCount < MIN_INDUSTRY_COUNT) {
            throw new BusinessException("行业快照覆盖不足，至少需要" + MIN_INDUSTRY_COUNT + "个行业");
        }
        int historicalIndustrySamples = requiredNonNegativeInt(training, "historical_industry_sample_count");
        int currentFallbackSamples = requiredNonNegativeInt(training, "current_master_fallback_sample_count");
        if (historicalIndustrySamples + currentFallbackSamples != trainingSampleCount) {
            throw new BusinessException("行业历史覆盖样本数与训练样本总数不一致");
        }
        double historicalIndustryRate = decimal(training, "historical_industry_coverage_rate", false);
        double currentFallbackRate = decimal(training, "current_master_fallback_rate", false);
        if (historicalIndustryRate < 0D || historicalIndustryRate > 1D
                || currentFallbackRate < 0D || currentFallbackRate > 1D
                || Math.abs(historicalIndustryRate + currentFallbackRate - 1D) > 0.0001D) {
            throw new BusinessException("行业历史覆盖率或当前行业回退比例无效");
        }
        if (strings(training.getJSONArray("industry_classifications")).isEmpty()) {
            throw new BusinessException("训练制品缺少行业分类标准");
        }
        LocalDate validationStart = requiredDate(validation, "start_date");
        LocalDate validationEnd = requiredDate(validation, "end_date");
        if (validationStart.isAfter(validationEnd)) throw new BusinessException("验证区间起止日期无效");
        requiredPositiveInt(validation, "sample_count");
        if (!Boolean.TRUE.equals(validation.getBoolean("passed"))) {
            throw new BusinessException("样本外验证未通过的制品不能进入线上观察");
        }
        int completeWindowCount = requiredPositiveInt(validation, "complete_window_count");
        int passedWindowCount = requiredPositiveInt(validation, "passed_window_count");
        int recentWindowCount = requiredPositiveInt(validation, "recent_window_count");
        int recentPassedWindowCount = requiredPositiveInt(validation, "recent_passed_window_count");
        if (completeWindowCount < MIN_COMPLETE_WINDOWS
                || passedWindowCount > completeWindowCount
                || passedWindowCount * 3 < completeWindowCount * 2) {
            throw new BusinessException("完整样本外窗口不足或总体通过窗口少于三分之二");
        }
        if (recentPassedWindowCount > recentWindowCount
                || recentPassedWindowCount * 3 < recentWindowCount * 2) {
            throw new BusinessException("最近样本外窗口通过率低于三分之二");
        }
        double rankIc = decimal(validation, "rank_ic", false);
        double topDecileReturn = decimal(validation, "top_decile_return", false);
        double directionalAccuracy = decimal(validation, "directional_accuracy", false);
        if (rankIc <= 0D || topDecileReturn <= 0D || directionalAccuracy <= 0.5D) {
            throw new BusinessException("样本外RankIC、Top10%行业超额或方向准确率未达到观察门槛");
        }
        decimal(calibration, "residual_std", true);
        JSONArray bins = calibration.getJSONArray("bins");
        if (bins == null || bins.isEmpty()) throw new BusinessException("缺少置信度校准分箱");
        double previousUpper = -1D;
        for (int i = 0; i < bins.size(); i++) {
            JSONObject bin = bins.getJSONObject(i);
            double lower = decimal(bin, "lower", false);
            double upper = decimal(bin, "upper", true);
            if (lower < 0D || lower >= upper || (i > 0 && Math.abs(lower - previousUpper) > 1.0e-9)) {
                throw new BusinessException("置信度分箱必须从0开始且连续递增");
            }
            if (i == 0 && Math.abs(lower) > 1.0e-9) throw new BusinessException("置信度首个分箱必须从0开始");
            previousUpper = upper;
            double confidence = decimal(bin, "confidence", false);
            if (confidence < 0D || confidence > 1D) throw new BusinessException("置信度校准值必须在0到1之间");
        }
        JSONArray importance = payload.getJSONArray("feature_importance");
        if (importance == null || importance.size() != features.size()) {
            throw new BusinessException("特征重要性必须覆盖全部线上特征");
        }
        for (int i = 0; i < importance.size(); i++) {
            JSONObject item = importance.getJSONObject(i);
            if (item == null || !features.get(i).equals(item.getString("feature"))) {
                throw new BusinessException("特征重要性名称或顺序与线上特征不一致");
            }
            decimal(item, "importance", false);
        }
    }

    private QuantMlModelVersionEntity toEntity(ValidatedArtifact artifact, String fileName, Long employeeId) {
        JSONObject payload = artifact.payload;
        JSONObject training = payload.getJSONObject("training");
        JSONObject validation = payload.getJSONObject("validation");
        QuantMlModelVersionEntity entity = new QuantMlModelVersionEntity();
        entity.setModelVersion(payload.getString("model_version"));
        entity.setSchemaVersion(SCHEMA_VERSION);
        entity.setAlgorithm(ALGORITHM);
        entity.setStatus("OBSERVING");
        entity.setPredictionHorizonDays(payload.getInteger("prediction_horizon_days"));
        entity.setFeatureNamesJson(payload.getJSONArray("feature_names").toJSONString());
        entity.setModelPayloadJson(payload.toJSONString());
        entity.setTrainingStartDate(LocalDate.parse(training.getString("start_date")));
        entity.setTrainingEndDate(LocalDate.parse(training.getString("end_date")));
        entity.setValidationStartDate(LocalDate.parse(validation.getString("start_date")));
        entity.setValidationEndDate(LocalDate.parse(validation.getString("end_date")));
        entity.setValidationSummaryJson(validation.toJSONString());
        entity.setFeatureImportanceJson(payload.getJSONArray("feature_importance").toJSONString());
        entity.setCalibrationJson(payload.getJSONObject("calibration").toJSONString());
        entity.setArtifactSha256(artifact.payloadSha256);
        entity.setArtifactFileName(StringUtils.abbreviate(StringUtils.defaultIfBlank(fileName, "model-artifact.json"), 255));
        entity.setCreatedBy(employeeId);
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        entity.setRemark("离线训练制品已校验，仅用于挑战者旁路观察，不影响正式排序");
        return entity;
    }

    private QuantMlModelVersionVO toVO(QuantMlModelVersionEntity entity) {
        QuantMlModelVersionVO vo = new QuantMlModelVersionVO();
        vo.setModelId(entity.getModelId());
        vo.setModelVersion(entity.getModelVersion());
        vo.setSchemaVersion(entity.getSchemaVersion());
        vo.setAlgorithm(entity.getAlgorithm());
        vo.setStatus(entity.getStatus());
        vo.setPredictionHorizonDays(entity.getPredictionHorizonDays());
        try {
            List<String> featureNames = JSON.parseArray(entity.getFeatureNamesJson(), String.class);
            vo.setFeatureNames(featureNames == null ? new ArrayList<>() : featureNames);
        } catch (Exception ignored) {
            vo.setFeatureNames(new ArrayList<>());
        }
        vo.setTrainingStartDate(entity.getTrainingStartDate());
        vo.setTrainingEndDate(entity.getTrainingEndDate());
        vo.setValidationStartDate(entity.getValidationStartDate());
        vo.setValidationEndDate(entity.getValidationEndDate());
        vo.setValidationSummaryJson(entity.getValidationSummaryJson());
        vo.setFeatureImportanceJson(entity.getFeatureImportanceJson());
        vo.setArtifactSha256(entity.getArtifactSha256());
        vo.setArtifactFileName(entity.getArtifactFileName());
        vo.setCreatedBy(entity.getCreatedBy());
        vo.setCreateTime(entity.getCreateTime());
        vo.setRemark(entity.getRemark());
        return vo;
    }

    private JSONObject requiredObject(JSONObject payload, String key) {
        JSONObject value = payload.getJSONObject(key);
        if (value == null) throw new BusinessException("缺少" + key);
        return value;
    }

    private void validateVector(JSONArray values, String name, int size, boolean positive) {
        if (values == null || values.size() != size) throw new BusinessException(name + "维度必须为" + size);
        for (int i = 0; i < values.size(); i++) {
            double value;
            try {
                value = Double.parseDouble(values.getString(i));
            } catch (Exception e) {
                throw new BusinessException(name + "包含无效数值");
            }
            if (!Double.isFinite(value) || (positive && value <= 0D)) {
                throw new BusinessException(name + "包含非有限值或非正缩放值");
            }
        }
    }

    private double decimal(JSONObject object, String key, boolean positive) {
        double value;
        try {
            value = Double.parseDouble(object.getString(key));
        } catch (Exception e) {
            throw new BusinessException("字段" + key + "不是有效数值");
        }
        if (!Double.isFinite(value) || (positive && value <= 0D)) throw new BusinessException("字段" + key + "数值无效");
        return value;
    }

    private LocalDate requiredDate(JSONObject object, String key) {
        try {
            return LocalDate.parse(object.getString(key));
        } catch (Exception e) {
            throw new BusinessException("字段" + key + "不是有效日期");
        }
    }

    private int requiredPositiveInt(JSONObject object, String key) {
        Integer value = object.getInteger(key);
        if (value == null || value <= 0) throw new BusinessException("字段" + key + "必须为正整数");
        return value;
    }

    private int requiredNonNegativeInt(JSONObject object, String key) {
        Integer value = object.getInteger(key);
        if (value == null || value < 0) throw new BusinessException("字段" + key + "必须为非负整数");
        return value;
    }

    private List<String> strings(JSONArray array) {
        if (array == null) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) result.add(array.getString(i));
        return result;
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte item : digest) result.append(String.format("%02x", item & 0xff));
            return result.toString();
        } catch (Exception e) {
            throw new BusinessException("无法计算模型制品校验和");
        }
    }

    static class ValidatedArtifact {
        private final JSONObject payload;
        private final String payloadSha256;

        ValidatedArtifact(JSONObject payload, String payloadSha256) {
            this.payload = payload;
            this.payloadSha256 = payloadSha256;
        }

        JSONObject getPayload() {
            return payload;
        }
    }
}
