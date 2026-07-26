package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class QuantLimitPriceLookup {

    private static final String PROVIDER = "ZHITU";
    private static final String DATA_TYPE = "LIMIT_PRICE";

    @Resource
    private QuantExternalDataCacheDao cacheDao;

    private final Map<Long, Map<LocalDate, LimitPrice>> localCache = new ConcurrentHashMap<>();

    public LimitPrice find(Long securityId, LocalDate tradeDate) {
        if (securityId == null || tradeDate == null) return null;
        try {
            Map<LocalDate, LimitPrice> values = localCache.computeIfAbsent(securityId, this::load);
            return values.get(tradeDate);
        } catch (RuntimeException e) {
            log.debug("未读取到知兔历史涨跌停缓存，继续使用交易规则推算：{}", e.getMessage());
            return null;
        }
    }

    public void evict(Long securityId) {
        if (securityId != null) localCache.remove(securityId);
    }

    private Map<LocalDate, LimitPrice> load(Long securityId) {
        QuantExternalDataCacheEntity cache = cacheDao.selectOne(new LambdaQueryWrapper<QuantExternalDataCacheEntity>()
                .eq(QuantExternalDataCacheEntity::getProvider, PROVIDER)
                .eq(QuantExternalDataCacheEntity::getDataType, DATA_TYPE)
                .eq(QuantExternalDataCacheEntity::getSecurityId, securityId)
                .last("LIMIT 1"));
        if (cache == null || cache.getPayloadJson() == null) return Collections.emptyMap();
        JSONArray rows = values(JSONObject.parseObject(cache.getPayloadJson()));
        Map<LocalDate, LimitPrice> result = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            try {
                LocalDate date = LocalDate.parse(row.getString("t"));
                BigDecimal upper = row.getBigDecimal("h");
                BigDecimal lower = row.getBigDecimal("l");
                if (upper != null && lower != null) result.put(date, new LimitPrice(upper, lower));
            } catch (DateTimeParseException ignored) {
                // Ignore malformed external rows and keep other dates usable.
            }
        }
        return result;
    }

    private JSONArray values(JSONObject root) {
        JSONArray rows = root.getJSONArray("value");
        return rows == null ? new JSONArray() : rows;
    }

    @Data
    public static class LimitPrice {
        private final BigDecimal upper;
        private final BigDecimal lower;
    }
}
