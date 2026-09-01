package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 与离线训练脚本使用同一组连续特征的纯 Java Ridge 推理引擎。 */
public class QuantRidgeInferenceEngine {

    public static final List<String> FEATURE_NAMES = Arrays.asList(
            "close_ma20_gap", "close_ma60_gap", "ma20_ma60_gap", "return_20d",
            "rsi_14", "volume_ratio_5_20", "atr_14_pct", "drawdown_20d",
            "up_day_ratio_20", "volatility_20d", "log_amount_20d");

    public Prediction predict(Config config, List<QuantDailyQuoteEntity> source) {
        double[] features = features(source);
        if (features == null) return null;
        double prediction = config.intercept;
        for (int i = 0; i < features.length; i++) {
            double scale = Math.abs(config.scales[i]) < 1.0e-12 ? 1D : config.scales[i];
            prediction += ((features[i] - config.means[i]) / scale) * config.coefficients[i];
        }
        double residualStd = Math.max(config.residualStd, 1.0e-8);
        double standardizedStrength = Math.abs(prediction) / residualStd;
        double confidence = config.confidence(standardizedStrength);
        String direction = prediction > residualStd * 0.15D ? "POSITIVE"
                : prediction < -residualStd * 0.15D ? "NEGATIVE" : "NEUTRAL";
        return new Prediction(
                BigDecimal.valueOf(prediction * 100D).setScale(3, RoundingMode.HALF_UP),
                BigDecimal.valueOf(confidence * 100D).setScale(1, RoundingMode.HALF_UP),
                direction);
    }

    double[] features(List<QuantDailyQuoteEntity> source) {
        if (source == null || source.size() < 61) return null;
        List<QuantDailyQuoteEntity> quotes = new ArrayList<>(source);
        quotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
        int n = quotes.size();
        double close = positive(quotes.get(n - 1).getClosePrice());
        if (close <= 0D) return null;
        double ma20 = averagePrice(quotes, n - 20, n);
        double ma60 = averagePrice(quotes, n - 60, n);
        double close20Ago = positive(quotes.get(n - 21).getClosePrice());
        double avgVolume5 = averageVolume(quotes, n - 5, n);
        double avgVolume20 = averageVolume(quotes, n - 20, n);
        double maxClose20 = 0D;
        double gain = 0D;
        double loss = 0D;
        double atr = 0D;
        double upDays = 0D;
        double returnMean = 0D;
        double[] returns = new double[20];
        for (int i = n - 20; i < n; i++) {
            double current = positive(quotes.get(i).getClosePrice());
            double previous = positive(quotes.get(i - 1).getClosePrice());
            if (current <= 0D || previous <= 0D) return null;
            double dailyReturn = current / previous - 1D;
            returns[i - (n - 20)] = dailyReturn;
            returnMean += dailyReturn;
            if (dailyReturn > 0D) upDays++;
            maxClose20 = Math.max(maxClose20, current);
        }
        for (int i = n - 14; i < n; i++) {
            double current = positive(quotes.get(i).getClosePrice());
            double previous = positive(quotes.get(i - 1).getClosePrice());
            double change = current - previous;
            if (change > 0D) gain += change;
            else loss -= change;
            double high = positive(quotes.get(i).getHighPrice());
            double low = positive(quotes.get(i).getLowPrice());
            if (high <= 0D || low <= 0D) return null;
            atr += Math.max(high - low, Math.max(Math.abs(high - previous), Math.abs(low - previous)));
        }
        gain /= 14D;
        loss /= 14D;
        double rsi = loss <= 1.0e-12 ? 100D : gain <= 1.0e-12 ? 0D : 100D - 100D / (1D + gain / loss);
        atr /= 14D;
        returnMean /= returns.length;
        double variance = 0D;
        for (double value : returns) variance += (value - returnMean) * (value - returnMean);
        double averageAmount20 = averageAmount(quotes, n - 20, n);
        if (ma20 <= 0D || ma60 <= 0D || close20Ago <= 0D || avgVolume20 <= 0D || averageAmount20 <= 0D) return null;
        return new double[]{
                close / ma20 - 1D,
                close / ma60 - 1D,
                ma20 / ma60 - 1D,
                close / close20Ago - 1D,
                rsi / 100D,
                avgVolume5 / avgVolume20,
                atr / close,
                close / maxClose20 - 1D,
                upDays / 20D,
                Math.sqrt(variance / returns.length),
                Math.log1p(averageAmount20)
        };
    }

    private double averagePrice(List<QuantDailyQuoteEntity> quotes, int from, int to) {
        double total = 0D;
        for (int i = from; i < to; i++) total += positive(quotes.get(i).getClosePrice());
        return total / Math.max(1, to - from);
    }

    private double averageVolume(List<QuantDailyQuoteEntity> quotes, int from, int to) {
        double total = 0D;
        for (int i = from; i < to; i++) total += quotes.get(i).getVolume() == null ? 0D : quotes.get(i).getVolume().doubleValue();
        return total / Math.max(1, to - from);
    }

    private double averageAmount(List<QuantDailyQuoteEntity> quotes, int from, int to) {
        double total = 0D;
        for (int i = from; i < to; i++) total += quotes.get(i).getAmount() == null ? 0D : quotes.get(i).getAmount().doubleValue();
        return total / Math.max(1, to - from);
    }

    private double positive(BigDecimal value) {
        return value == null ? 0D : value.doubleValue();
    }

    public static class Config {
        private final String modelVersion;
        private final double[] means;
        private final double[] scales;
        private final double[] coefficients;
        private final double intercept;
        private final double residualStd;
        private final List<ConfidenceBin> confidenceBins;

        private Config(String modelVersion, double[] means, double[] scales, double[] coefficients,
                       double intercept, double residualStd, List<ConfidenceBin> confidenceBins) {
            this.modelVersion = modelVersion;
            this.means = means;
            this.scales = scales;
            this.coefficients = coefficients;
            this.intercept = intercept;
            this.residualStd = residualStd;
            this.confidenceBins = confidenceBins;
        }

        public static Config fromPayload(JSONObject payload) {
            JSONArray means = payload.getJSONArray("feature_means");
            JSONArray scales = payload.getJSONArray("feature_scales");
            JSONArray coefficients = payload.getJSONArray("coefficients");
            JSONObject calibration = payload.getJSONObject("calibration");
            List<ConfidenceBin> bins = new ArrayList<>();
            JSONArray rows = calibration == null ? null : calibration.getJSONArray("bins");
            if (rows != null) {
                for (int i = 0; i < rows.size(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    bins.add(new ConfidenceBin(decimal(row, "lower"), decimal(row, "upper"),
                            clamp(decimal(row, "confidence"), 0D, 1D)));
                }
            }
            return new Config(payload.getString("model_version"), doubles(means), doubles(scales),
                    doubles(coefficients), decimal(payload, "intercept"),
                    calibration == null ? 0D : decimal(calibration, "residual_std"), bins);
        }

        double confidence(double strength) {
            for (ConfidenceBin bin : confidenceBins) {
                if (strength >= bin.lower && strength < bin.upper) return bin.confidence;
            }
            return confidenceBins.isEmpty() ? 0.5D : confidenceBins.get(confidenceBins.size() - 1).confidence;
        }

        public String getModelVersion() {
            return modelVersion;
        }

        private static double[] doubles(JSONArray values) {
            if (values == null) return new double[0];
            double[] result = new double[values.size()];
            for (int i = 0; i < values.size(); i++) result[i] = Double.parseDouble(values.getString(i));
            return result;
        }

        private static double decimal(JSONObject object, String key) {
            String value = object == null ? null : object.getString(key);
            return value == null ? 0D : Double.parseDouble(value);
        }

        private static double clamp(double value, double min, double max) {
            return Math.max(min, Math.min(max, value));
        }
    }

    private static class ConfidenceBin {
        private final double lower;
        private final double upper;
        private final double confidence;

        private ConfidenceBin(double lower, double upper, double confidence) {
            this.lower = lower;
            this.upper = upper;
            this.confidence = confidence;
        }
    }

    public static class Prediction {
        private final BigDecimal predictionPct;
        private final BigDecimal confidencePct;
        private final String direction;

        Prediction(BigDecimal predictionPct, BigDecimal confidencePct, String direction) {
            this.predictionPct = predictionPct;
            this.confidencePct = confidencePct;
            this.direction = direction;
        }

        public BigDecimal getPredictionPct() {
            return predictionPct;
        }

        public BigDecimal getConfidencePct() {
            return confidencePct;
        }

        public String getDirection() {
            return direction;
        }
    }
}
