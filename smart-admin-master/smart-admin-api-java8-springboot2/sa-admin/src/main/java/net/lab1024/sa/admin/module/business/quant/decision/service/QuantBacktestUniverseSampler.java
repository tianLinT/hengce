package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 按标的类型、市场和行业进行确定性比例分层抽样。
 *
 * <p>层内按证券代码均匀取点，不使用随机数，也不使用当前策略评分，确保相同股票池和参数得到相同样本。</p>
 */
final class QuantBacktestUniverseSampler {

    private static final Comparator<QuantSecurityEntity> SECURITY_ORDER = Comparator
            .comparing(QuantSecurityEntity::getSymbol, Comparator.nullsLast(String::compareTo))
            .thenComparing(QuantSecurityEntity::getSecurityId, Comparator.nullsLast(Long::compareTo));

    private QuantBacktestUniverseSampler() {
    }

    static List<QuantSecurityEntity> sample(List<QuantSecurityEntity> universe,
                                             Map<Long, String> industryBySecurityId,
                                             int requestedLimit) {
        int limit = Math.max(1, requestedLimit);
        if (universe == null || universe.isEmpty()) return new ArrayList<>();
        if (universe.size() <= limit) {
            List<QuantSecurityEntity> all = new ArrayList<>(universe);
            all.sort(SECURITY_ORDER);
            return all;
        }

        Map<String, List<QuantSecurityEntity>> strata = new TreeMap<>();
        for (QuantSecurityEntity security : universe) {
            String industry = industryBySecurityId.get(security.getSecurityId());
            String key = StringUtils.defaultString(security.getSecurityType(), "OTHER") + "|"
                    + StringUtils.defaultString(security.getMarket(), "OTHER") + "|"
                    + StringUtils.defaultIfBlank(industry, "未分类");
            strata.computeIfAbsent(key, ignored -> new ArrayList<>()).add(security);
        }
        strata.values().forEach(items -> items.sort(SECURITY_ORDER));

        Map<String, Integer> quotas = proportionalQuotas(strata, universe.size(), limit);
        List<QuantSecurityEntity> result = new ArrayList<>(limit);
        for (Map.Entry<String, List<QuantSecurityEntity>> entry : strata.entrySet()) {
            List<QuantSecurityEntity> items = entry.getValue();
            int quota = quotas.get(entry.getKey());
            for (int i = 0; i < quota; i++) {
                int index = (int) Math.floor((i + 0.5D) * items.size() / quota);
                result.add(items.get(Math.min(index, items.size() - 1)));
            }
        }
        result.sort(SECURITY_ORDER);
        return result;
    }

    private static Map<String, Integer> proportionalQuotas(Map<String, List<QuantSecurityEntity>> strata,
                                                            int total,
                                                            int limit) {
        Map<String, Integer> quotas = new HashMap<>();
        List<QuotaRemainder> remainders = new ArrayList<>();
        int allocated = 0;
        for (Map.Entry<String, List<QuantSecurityEntity>> entry : strata.entrySet()) {
            double exact = (double) entry.getValue().size() * limit / total;
            int floor = Math.min(entry.getValue().size(), (int) Math.floor(exact));
            quotas.put(entry.getKey(), floor);
            allocated += floor;
            remainders.add(new QuotaRemainder(entry.getKey(), exact - floor, entry.getValue().size()));
        }
        remainders.sort(Comparator.comparingDouble(QuotaRemainder::getRemainder).reversed()
                .thenComparing(QuotaRemainder::getKey));
        while (allocated < limit) {
            boolean changed = false;
            for (QuotaRemainder remainder : remainders) {
                int current = quotas.get(remainder.getKey());
                if (current >= remainder.getCapacity()) continue;
                quotas.put(remainder.getKey(), current + 1);
                allocated++;
                changed = true;
                if (allocated == limit) break;
            }
            if (!changed) break;
        }
        return quotas;
    }

    private static final class QuotaRemainder {
        private final String key;
        private final double remainder;
        private final int capacity;

        private QuotaRemainder(String key, double remainder, int capacity) {
            this.key = key;
            this.remainder = remainder;
            this.capacity = capacity;
        }

        private String getKey() { return key; }
        private double getRemainder() { return remainder; }
        private int getCapacity() { return capacity; }
    }
}
