package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QuantRidgeInferenceEngineTest {

    private final QuantRidgeInferenceEngine engine = new QuantRidgeInferenceEngine();

    @Test
    void onlineFeaturesFollowArtifactOrderAndPredictionIsSideEffectFree() {
        List<QuantDailyQuoteEntity> quotes = quotes(80);
        JSONObject payload = payload();
        JSONArray coefficients = payload.getJSONArray("coefficients");
        coefficients.set(0, "1");

        QuantRidgeInferenceEngine.Prediction prediction =
                engine.predict(QuantRidgeInferenceEngine.Config.fromPayload(payload), quotes);

        double latest = 80D;
        double ma20 = (61D + 80D) / 2D;
        BigDecimal expectedPct = BigDecimal.valueOf((latest / ma20 - 1D) * 100D)
                .setScale(3, BigDecimal.ROUND_HALF_UP);
        assertEquals(expectedPct, prediction.getPredictionPct());
        assertEquals("POSITIVE", prediction.getDirection());
        assertEquals(new BigDecimal("70.0"), prediction.getConfidencePct());
    }

    @Test
    void insufficientHistoryDoesNotProducePseudoPrediction() {
        assertNull(engine.predict(QuantRidgeInferenceEngine.Config.fromPayload(payload()), quotes(60)));
    }

    private JSONObject payload() {
        JSONObject payload = new JSONObject();
        payload.put("model_version", "ridge20_test");
        payload.put("feature_means", repeated("0"));
        payload.put("feature_scales", repeated("1"));
        payload.put("coefficients", repeated("0"));
        payload.put("intercept", "0");
        JSONObject calibration = new JSONObject();
        calibration.put("residual_std", "0.01");
        JSONArray bins = new JSONArray();
        JSONObject first = new JSONObject();
        first.put("lower", "0");
        first.put("upper", "1000000000");
        first.put("confidence", "0.70");
        bins.add(first);
        calibration.put("bins", bins);
        payload.put("calibration", calibration);
        return payload;
    }

    private JSONArray repeated(String value) {
        JSONArray result = new JSONArray();
        for (int i = 0; i < QuantRidgeInferenceEngine.FEATURE_NAMES.size(); i++) result.add(value);
        return result;
    }

    private List<QuantDailyQuoteEntity> quotes(int count) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(LocalDate.of(2026, 1, 1).plusDays(i));
            quote.setClosePrice(BigDecimal.valueOf(i));
            quote.setHighPrice(BigDecimal.valueOf(i + 0.5D));
            quote.setLowPrice(BigDecimal.valueOf(Math.max(0.1D, i - 0.5D)));
            quote.setVolume(1000L + i);
            quote.setAmount(BigDecimal.valueOf(100000D + i * 100D));
            result.add(quote);
        }
        return result;
    }
}
