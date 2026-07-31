package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareInsightClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialMetricService;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 个股研究编排服务。
 *
 * <p>负责读取AKShare研究数据、保存原始响应、提供数据库缓存降级，并将财务摘要
 * 标准化到基本面因子表。原始响应用于追溯和页面复用，标准化指标用于量化评分。</p>
 */
@Slf4j
@Service
public class QuantCompanyInsightService {

    private static final String PROVIDER = "AKSHARE";
    private static final String DATA_TYPE_PREFIX = "COMPANY_";
    private static final DateTimeFormatter REPORT_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    @Resource
    private AkshareInsightClient insightClient;
    @Resource
    private QuantExternalDataCacheDao cacheDao;
    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantFinancialMetricService financialMetricService;

    /** 查询个股研究数据；优先使用有效数据库缓存，强制刷新时直接请求AKShare。 */
    public JSONObject getCompany(String symbol, String view, Integer limit, boolean forceRefresh) {
        String normalizedView = StringUtils.defaultIfBlank(view, "profile").trim().toLowerCase(Locale.ROOT);
        QuantSecurityEntity security = findSecurity(symbol);
        String normalizedSymbol = security == null
                ? StringUtils.upperCase(StringUtils.trimToEmpty(symbol)) : security.getSymbol();
        String dataType = DATA_TYPE_PREFIX + normalizedView.toUpperCase(Locale.ROOT);
        QuantExternalDataCacheEntity cached = findCache(dataType, normalizedSymbol);
        if (!forceRefresh && isFresh(cached)) {
            JSONObject root = parsePayload(cached);
            if (root != null) {
                decorateStorage(root, cached, "DATABASE_CACHE");
                return root;
            }
        }

        try {
            JSONObject root = insightClient.getCompany(normalizedSymbol, normalizedView, limit, forceRefresh);
            persist(root, security, normalizedSymbol, normalizedView, dataType);
            return root;
        } catch (BusinessException exception) {
            markError(dataType, normalizedSymbol, exception.getMessage());
            JSONObject stale = parsePayload(cached);
            if (stale == null) throw exception;
            appendWarning(stale, "AKShare刷新失败，当前展示数据库中的上一次成功数据");
            decorateStorage(stale, cached, "DATABASE_STALE_CACHE");
            return stale;
        }
    }

    private void persist(JSONObject root, QuantSecurityEntity security, String symbol,
                         String view, String dataType) {
        LocalDateTime fetchedAt = parseDataTime(root.getString("dataTime"));
        try {
            QuantExternalDataCacheEntity cache = new QuantExternalDataCacheEntity();
            cache.setProvider(PROVIDER);
            cache.setDataType(dataType);
            cache.setSecurityId(security == null ? null : security.getSecurityId());
            cache.setSymbol(symbol);
            cache.setPayloadJson(root.toJSONString());
            cache.setFetchedAt(fetchedAt);
            cache.setExpiresAt(fetchedAt.plusSeconds(ttlSeconds(view)));
            cache.setUpdateTime(LocalDateTime.now());
            cacheDao.upsert(cache);
            decorateStorage(root, cache, "AKSHARE_LIVE");
            if (security != null && "financial".equals(view)) {
                financialMetricService.upsertAkshareMetrics(
                        security.getSecurityId(), findIndustry(symbol), fetchedAt, parseFinancialMetrics(root));
            }
        } catch (RuntimeException exception) {
            log.warn("保存AKShare个股研究数据失败：{} {}", symbol, view, exception);
            appendWarning(root, "资料展示正常，但数据库保存失败，请检查研究数据表是否已创建");
            root.put("persisted", false);
        }
    }

    private QuantSecurityEntity findSecurity(String symbol) {
        String normalized = StringUtils.upperCase(StringUtils.trimToEmpty(symbol));
        String code = StringUtils.substringBefore(normalized, ".");
        if (StringUtils.isBlank(code)) return null;
        return securityDao.selectOne(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .and(wrapper -> wrapper.eq(QuantSecurityEntity::getSymbol, normalized)
                        .or().eq(QuantSecurityEntity::getCode, code))
                .orderByDesc(QuantSecurityEntity::getListedFlag)
                .last("LIMIT 1"));
    }

    private QuantExternalDataCacheEntity findCache(String dataType, String symbol) {
        if (StringUtils.isBlank(symbol)) return null;
        try {
            return cacheDao.selectOne(new LambdaQueryWrapper<QuantExternalDataCacheEntity>()
                    .eq(QuantExternalDataCacheEntity::getProvider, PROVIDER)
                    .eq(QuantExternalDataCacheEntity::getDataType, dataType)
                    .eq(QuantExternalDataCacheEntity::getSymbol, symbol)
                    .last("LIMIT 1"));
        } catch (RuntimeException exception) {
            log.warn("读取AKShare个股研究缓存失败：{} {}", symbol, dataType, exception);
            return null;
        }
    }

    private boolean isFresh(QuantExternalDataCacheEntity cache) {
        return cache != null && cache.getExpiresAt() != null
                && cache.getExpiresAt().isAfter(LocalDateTime.now());
    }

    private JSONObject parsePayload(QuantExternalDataCacheEntity cache) {
        if (cache == null || StringUtils.isBlank(cache.getPayloadJson())) return null;
        try {
            return JSON.parseObject(cache.getPayloadJson());
        } catch (RuntimeException exception) {
            log.warn("AKShare个股研究缓存JSON无法解析：{}", cache.getSymbol());
            return null;
        }
    }

    private void markError(String dataType, String symbol, String error) {
        try {
            cacheDao.markError(PROVIDER, dataType, symbol,
                    StringUtils.abbreviate(StringUtils.defaultIfBlank(error, "请求失败"), 500));
        } catch (RuntimeException ignored) {
            log.debug("记录AKShare个股研究失败状态未成功", ignored);
        }
    }

    private void decorateStorage(JSONObject root, QuantExternalDataCacheEntity cache, String source) {
        root.put("persisted", true);
        root.put("storageSource", source);
        if (cache != null && cache.getFetchedAt() != null) {
            root.put("persistedAt", cache.getFetchedAt().toString());
        }
    }

    private void appendWarning(JSONObject root, String warning) {
        JSONArray warnings = root.getJSONArray("warnings");
        if (warnings == null) {
            warnings = new JSONArray();
            root.put("warnings", warnings);
        }
        if (!warnings.contains(warning)) warnings.add(warning);
    }

    private long ttlSeconds(String view) {
        if ("profile".equals(view)) return 7L * 24 * 3600;
        if ("financial".equals(view)) return 24L * 3600;
        if ("forecast".equals(view)) return 12L * 3600;
        return 30L * 60;
    }

    private LocalDateTime parseDataTime(String value) {
        try {
            return StringUtils.isBlank(value) ? LocalDateTime.now() : LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            return LocalDateTime.now();
        }
    }

    private String findIndustry(String symbol) {
        QuantExternalDataCacheEntity profile = findCache(DATA_TYPE_PREFIX + "PROFILE", symbol);
        JSONObject root = parsePayload(profile);
        if (root == null) return null;
        JSONArray sections = root.getJSONArray("sections");
        if (sections == null) return null;
        for (int i = 0; i < sections.size(); i++) {
            JSONArray rows = sections.getJSONObject(i).getJSONArray("rows");
            if (rows == null) continue;
            for (int j = 0; j < rows.size(); j++) {
                JSONObject row = rows.getJSONObject(j);
                String industry = row.getString("所属行业");
                if (StringUtils.isNotBlank(industry)) return industry.trim();
            }
        }
        return null;
    }

    private List<QuantFinancialMetricEntity> parseFinancialMetrics(JSONObject root) {
        JSONObject section = financialSection(root);
        if (section == null) return new ArrayList<>();
        JSONArray rows = section.getJSONArray("rows");
        if (rows == null || rows.isEmpty()) return new ArrayList<>();
        Map<String, JSONObject> metrics = new LinkedHashMap<>();
        Set<String> periods = new TreeSet<>(Comparator.reverseOrder());
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String name = row.getString("指标");
            if (StringUtils.isNotBlank(name)
                    && (!metrics.containsKey(name) || "常用指标".equals(row.getString("选项")))) {
                metrics.put(name, row);
            }
            for (String key : row.keySet()) {
                if (key != null && key.matches("\\d{8}")) periods.add(key);
            }
        }
        List<QuantFinancialMetricEntity> result = new ArrayList<>();
        for (String period : periods) {
            LocalDate reportDate;
            try {
                reportDate = LocalDate.parse(period, REPORT_DATE_FORMAT);
            } catch (DateTimeParseException ignored) {
                continue;
            }
            QuantFinancialMetricEntity entity = new QuantFinancialMetricEntity();
            entity.setReportDate(reportDate);
            entity.setRoePct(value(metrics, "净资产收益率(ROE)", period));
            entity.setRevenueGrowthPct(value(metrics, "营业总收入增长率", period));
            entity.setNetProfitGrowthPct(value(metrics, "归属母公司净利润增长率", period));
            entity.setGrossMarginPct(value(metrics, "毛利率", period));
            entity.setNetMarginPct(value(metrics, "销售净利率", period));
            entity.setDebtRatioPct(value(metrics, "资产负债率", period));
            entity.setOperatingCashRevenueRatio(value(metrics, "经营活动净现金/销售收入", period));
            result.add(entity);
        }
        return result;
    }

    private JSONObject financialSection(JSONObject root) {
        JSONArray sections = root.getJSONArray("sections");
        if (sections == null) return null;
        for (int i = 0; i < sections.size(); i++) {
            JSONObject section = sections.getJSONObject(i);
            if ("financial".equals(section.getString("key"))) return section;
        }
        return null;
    }

    private BigDecimal value(Map<String, JSONObject> metrics, String name, String period) {
        JSONObject row = metrics.get(name);
        if (row == null) return null;
        Object raw = row.get(period);
        if (raw == null) return null;
        try {
            return new BigDecimal(String.valueOf(raw).replace(",", "").replace("%", "").trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
