package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.AllArgsConstructor;
import lombok.Getter;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 为每日免费额度选择缺失或最久未更新的知兔持久资料。 */
@Component
public class QuantZhituBatchPlanner {

    private static final List<String> DATA_TYPES = Arrays.asList(
            QuantZhituDataService.PROFILE,
            QuantZhituDataService.FINANCIAL,
            QuantZhituDataService.LIMIT_PRICE);

    public Plan plan(List<QuantSecurityEntity> securities, List<QuantExternalDataCacheEntity> caches,
                     LocalDateTime now, int requestLimit) {
        Map<String, QuantExternalDataCacheEntity> cacheMap = new HashMap<>();
        for (QuantExternalDataCacheEntity cache : caches) {
            if (cache.getSecurityId() != null && DATA_TYPES.contains(cache.getDataType())) {
                cacheMap.put(key(cache.getSecurityId(), cache.getDataType()), cache);
            }
        }

        List<Item> stale = new ArrayList<>();
        int fresh = 0;
        for (QuantSecurityEntity security : securities) {
            for (String dataType : DATA_TYPES) {
                QuantExternalDataCacheEntity cache = cacheMap.get(key(security.getSecurityId(), dataType));
                boolean missing = cache == null || cache.getFetchedAt() == null;
                boolean expired = !missing && (cache.getExpiresAt() == null || !cache.getExpiresAt().isAfter(now));
                if (!missing && !expired) {
                    fresh++;
                    continue;
                }
                stale.add(new Item(security.getSecurityId(), security.getSymbol(), security.getSecurityName(),
                        dataType, missing, cache == null ? null : cache.getFetchedAt()));
            }
        }

        stale.sort(Comparator.comparing(Item::isMissing).reversed()
                .thenComparing(Item::getFetchedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Item::getSecurityId)
                .thenComparingInt(item -> DATA_TYPES.indexOf(item.getDataType())));
        int limit = Math.max(0, Math.min(requestLimit, stale.size()));
        List<Item> selected = limit == 0 ? Collections.emptyList() : new ArrayList<>(stale.subList(0, limit));
        return new Plan(selected, stale.size(), fresh);
    }

    private String key(Long securityId, String dataType) {
        return securityId + ":" + dataType;
    }

    @Getter
    @AllArgsConstructor
    public static class Plan {
        private final List<Item> items;
        private final int staleTotal;
        private final int freshTotal;
    }

    @Getter
    @AllArgsConstructor
    public static class Item {
        private final Long securityId;
        private final String symbol;
        private final String securityName;
        private final String dataType;
        private final boolean missing;
        private final LocalDateTime fetchedAt;
    }
}
