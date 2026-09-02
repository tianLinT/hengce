package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class QuantFundamentalFactorScorer {

    public static final String MODEL_FINANCIAL = "FINANCIAL";
    public static final String MODEL_ORDINARY = "ORDINARY";

    public ScoreResult score(QuantFinancialMetricEntity metric) {
        ScoreResult result = new ScoreResult();
        if (metric == null) return result;
        boolean financialIndustry = isFinancialIndustry(metric.getIndustryName());
        result.setFinancialIndustry(financialIndustry);
        result.setModelCode(financialIndustry ? MODEL_FINANCIAL : MODEL_ORDINARY);
        result.setModelName(financialIndustry ? "金融行业基本面" : "普通企业基本面");

        List<WeightedValue> values = new ArrayList<>();
        if (financialIndustry) {
            add(values, metric.getRoePct(), 50, this::roeScore);
            add(values, metric.getRevenueGrowthPct(), 15, this::growthScore);
            add(values, metric.getNetProfitGrowthPct(), 35, this::growthScore);
        } else {
            add(values, metric.getRoePct(), 25, this::roeScore);
            add(values, metric.getRevenueGrowthPct(), 15, this::growthScore);
            add(values, metric.getNetProfitGrowthPct(), 20, this::growthScore);
            add(values, metric.getOperatingCashRevenueRatio(), 15, this::cashRevenueScore);
            add(values, metric.getDebtRatioPct(), 10, this::debtScore);
            add(values, metric.getGrossMarginPct(), 8, this::marginScore);
            add(values, metric.getNetMarginPct(), 7, this::marginScore);
        }
        result.setMetricCount(values.size());
        result.setDescription(financialIndustry
                ? "金融行业口径：ROE为核心，结合营收与净利润增长；不使用普通企业负债率和利润率阈值"
                : "普通企业口径：ROE与成长性结合现金质量、负债率和利润率");

        boolean sufficient = financialIndustry
                ? metric.getRoePct() != null
                    && (metric.getRevenueGrowthPct() != null || metric.getNetProfitGrowthPct() != null)
                : values.size() >= 3 && hasOrdinaryCoreMetric(metric) && hasOrdinaryQualityMetric(metric);
        if (!sufficient) {
            result.setStatus("数据不足");
            result.setDescription(result.getDescription() + (financialIndustry
                    ? "；至少需要ROE和一项增长指标"
                    : "；至少需要三项指标，且经营成长类和质量类均不可缺失"));
            return result;
        }

        int weightedTotal = values.stream().mapToInt(item -> item.score * item.weight).sum();
        int weightTotal = values.stream().mapToInt(item -> item.weight).sum();
        int rawScore = (int) Math.round((double) weightedTotal / weightTotal);
        result.setAvailable(true);
        result.setRawScore(rawScore);
        result.setStatus(rawScore >= 80 ? "优秀" : rawScore >= 65 ? "良好" : rawScore >= 50 ? "一般" : "偏弱");
        return result;
    }

    boolean isFinancialIndustry(String industryName) {
        String value = StringUtils.defaultString(industryName);
        return value.contains("银行") || value.contains("证券") || value.contains("券商")
                || value.contains("保险") || value.contains("多元金融") || value.contains("非银金融")
                || value.contains("金融服务") || value.contains("信托") || value.contains("期货");
    }

    private void add(List<WeightedValue> values, BigDecimal value, int weight, ValueScorer scorer) {
        if (value != null) values.add(new WeightedValue(weight, scorer.score(value.doubleValue())));
    }

    private boolean hasOrdinaryCoreMetric(QuantFinancialMetricEntity metric) {
        return metric.getRoePct() != null || metric.getRevenueGrowthPct() != null
                || metric.getNetProfitGrowthPct() != null;
    }

    private boolean hasOrdinaryQualityMetric(QuantFinancialMetricEntity metric) {
        return metric.getOperatingCashRevenueRatio() != null || metric.getDebtRatioPct() != null
                || metric.getGrossMarginPct() != null || metric.getNetMarginPct() != null;
    }

    private int roeScore(double value) {
        if (value >= 20) return 100;
        if (value >= 15) return 85;
        if (value >= 10) return 70;
        if (value >= 5) return 50;
        if (value >= 0) return 30;
        return 10;
    }

    private int growthScore(double value) {
        if (value >= 30) return 100;
        if (value >= 15) return 85;
        if (value >= 5) return 70;
        if (value >= 0) return 55;
        if (value >= -10) return 35;
        return 10;
    }

    private int cashRevenueScore(double value) {
        double percent = Math.abs(value) <= 3 ? value * 100 : value;
        if (percent >= 100) return 100;
        if (percent >= 80) return 80;
        if (percent >= 60) return 60;
        if (percent >= 30) return 40;
        return 20;
    }

    private int debtScore(double value) {
        if (value <= 30) return 100;
        if (value <= 50) return 80;
        if (value <= 65) return 60;
        if (value <= 80) return 35;
        return 10;
    }

    private int marginScore(double value) {
        if (value >= 30) return 100;
        if (value >= 20) return 85;
        if (value >= 10) return 65;
        if (value >= 5) return 50;
        if (value >= 0) return 35;
        return 10;
    }

    private interface ValueScorer { int score(double value); }

    private static class WeightedValue {
        private final int weight;
        private final int score;

        private WeightedValue(int weight, int score) {
            this.weight = weight;
            this.score = score;
        }
    }

    @Data
    public static class ScoreResult {
        private boolean available;
        private int rawScore;
        private int metricCount;
        private boolean financialIndustry;
        private String modelCode;
        private String modelName;
        private String status;
        private String description;
    }
}
