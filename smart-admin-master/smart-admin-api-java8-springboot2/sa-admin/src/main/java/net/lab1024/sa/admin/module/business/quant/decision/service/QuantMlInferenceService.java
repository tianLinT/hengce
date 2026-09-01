package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantMlModelVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantMlModelVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.Map;

/** 在线只加载已导入的OBSERVING模型并旁路推理，绝不改写正式推荐分。 */
@Slf4j
@Service
public class QuantMlInferenceService {

    @Resource
    private QuantMlModelVersionDao modelVersionDao;

    private final QuantRidgeInferenceEngine inferenceEngine = new QuantRidgeInferenceEngine();

    public Result enrich(List<QuantCandidateVO> candidates,
                         Map<Long, List<QuantDailyQuoteEntity>> quoteMap) {
        if (candidates == null || candidates.isEmpty()) return Result.noModel("当前没有可推理候选");
        QuantMlModelVersionEntity model;
        try {
            model = modelVersionDao.selectLatestObserving();
        } catch (Exception e) {
            log.warn("load observing ml model failed, challenger inference degraded", e);
            return Result.storageUnavailable("挑战者模型表不可用，请执行P2增量SQL");
        }
        if (model == null) return Result.noModel("尚未导入通过样本外验证的挑战者模型");
        QuantRidgeInferenceEngine.Config config;
        try {
            JSONObject payload = JSON.parseObject(model.getModelPayloadJson());
            config = QuantRidgeInferenceEngine.Config.fromPayload(payload);
        } catch (Exception e) {
            log.warn("parse observing ml model {} failed", model.getModelVersion(), e);
            return Result.invalidModel(model.getModelVersion(), "挑战者模型载荷无效，已停止旁路推理");
        }
        int predicted = 0;
        for (QuantCandidateVO candidate : candidates) {
            if (candidate == null || candidate.getSecurityId() == null
                    || !"STOCK".equalsIgnoreCase(candidate.getSecurityType())) continue;
            QuantRidgeInferenceEngine.Prediction prediction =
                    inferenceEngine.predict(config, quoteMap.get(candidate.getSecurityId()));
            if (prediction == null) continue;
            candidate.setChallengerPredictionPct(prediction.getPredictionPct());
            candidate.setChallengerConfidence(prediction.getConfidencePct());
            candidate.setChallengerDirection(prediction.getDirection());
            candidate.setChallengerModelVersion(model.getModelVersion());
            candidate.setChallengerStatus("OBSERVING");
            candidate.setChallengerNote("预测未来20个交易日行业相对收益，仅作旁路观察，不参与正式推荐分和排名");
            predicted++;
        }
        return Result.available(model.getModelVersion(), predicted);
    }

    public static class Result {
        private final boolean modelAvailable;
        private final boolean storageAvailable;
        private final String modelVersion;
        private final String status;
        private final int predictedCount;
        private final String note;

        private Result(boolean modelAvailable, boolean storageAvailable, String modelVersion,
                       String status, int predictedCount, String note) {
            this.modelAvailable = modelAvailable;
            this.storageAvailable = storageAvailable;
            this.modelVersion = modelVersion;
            this.status = status;
            this.predictedCount = predictedCount;
            this.note = note;
        }

        static Result available(String modelVersion, int predictedCount) {
            return new Result(true, true, modelVersion, "OBSERVING", predictedCount,
                    "挑战者模型仅旁路观察，不参与正式排序");
        }

        static Result noModel(String note) {
            return new Result(false, true, null, "NOT_IMPORTED", 0, note);
        }

        static Result storageUnavailable(String note) {
            return new Result(false, false, null, "STORAGE_UNAVAILABLE", 0, note);
        }

        static Result invalidModel(String modelVersion, String note) {
            return new Result(false, true, modelVersion, "INVALID", 0, note);
        }

        public boolean isModelAvailable() {
            return modelAvailable;
        }

        public boolean isStorageAvailable() {
            return storageAvailable;
        }

        public String getModelVersion() {
            return modelVersion;
        }

        public String getStatus() {
            return status;
        }

        public int getPredictedCount() {
            return predictedCount;
        }

        public String getNote() {
            return note;
        }
    }
}
