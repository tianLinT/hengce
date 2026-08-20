package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.ZhituApiClient;
import net.lab1024.sa.admin.module.business.quant.market.config.ZhituApiConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituCompanyProfileVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituFinancialMetricVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituIntradayDailyKVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituLimitPriceVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituRealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituStockDataVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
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
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantZhituDataService {

    private static final String PROVIDER = "ZHITU";
    private static final String QUOTE = "REALTIME_QUOTE";
    private static final String INTRADAY_DAILY_K = "INTRADAY_DAILY_K";
    static final String PROFILE = "COMPANY_PROFILE";
    static final String FINANCIAL = "FINANCIAL_RATIOS";
    static final String LIMIT_PRICE = "LIMIT_PRICE";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource private ZhituApiConfig config;
    @Resource private ZhituApiClient client;
    @Resource private ZhituApiQuotaService quotaService;
    @Resource private QuantExternalDataCacheDao cacheDao;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantLimitPriceLookup limitPriceLookup;
    @Resource private QuantFinancialMetricService financialMetricService;
    @Resource private QuantSecurityMasterDataService securityMasterDataService;

    public ResponseDTO<ZhituStockDataVO> getStockData(Long securityId, boolean refresh) {
        QuantSecurityEntity security = requireStock(securityId);
        List<String> warnings = new ArrayList<>();
        if (refresh) refresh(security, warnings);
        ZhituStockDataVO result = buildBundle(security, warnings);
        return ResponseDTO.ok(result);
    }

    public ResponseDTO<ZhituStockDataVO> refreshIntradayDailyK(Long securityId) {
        QuantSecurityEntity security = requireStock(securityId);
        List<String> warnings = new ArrayList<>();
        if (!client.isConfigured()) {
            warnings.add(config.isEnabled() ? "尚未配置知兔Token" : "知兔数据源未启用");
        } else {
            safeRefresh(security, INTRADAY_DAILY_K, config.getIntradayKCacheSeconds(),
                    () -> client.getIntradayDailyK(security.getSymbol()), warnings);
        }
        return ResponseDTO.ok(buildBundle(security, warnings));
    }

    public ResponseDTO<String> syncStockList() {
        JSONObject root = client.getStockList();
        JSONArray rows = values(root);
        Map<String, QuantSecurityEntity> existing = securityDao.selectList(null).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSymbol, item -> item, (left, right) -> left));
        Map<String, QuantSecurityEntity> stocks = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String symbol = normalizeSymbol(row.getString("dm"), row.getString("jys"));
            if (!isAshare(symbol)) continue;
            QuantSecurityEntity security = new QuantSecurityEntity();
            security.setSymbol(symbol);
            security.setCode(symbol.substring(0, symbol.indexOf('.')));
            security.setSecurityName(StringUtils.defaultIfBlank(row.getString("mc"),
                    existing.containsKey(symbol) ? existing.get(symbol).getSecurityName() : symbol));
            security.setSecurityType("STOCK");
            security.setMarket(symbol.substring(symbol.indexOf('.') + 1));
            security.setRegion("CN");
            security.setListedFlag(true);
            security.setDeletedFlag(false);
            security.setT0AllowedFlag(false);
            security.setCreateTime(now);
            security.setUpdateTime(now);
            securityMasterDataService.fillDefaultMasterData(security);
            stocks.put(symbol, security);
        }
        List<QuantSecurityEntity> values = new ArrayList<>(stocks.values());
        for (int from = 0; from < values.size(); from += 500) {
            securityDao.upsertZhituBatch(values.subList(from, Math.min(from + 500, values.size())));
        }
        int updated = (int) stocks.keySet().stream().filter(existing::containsKey).count();
        int inserted = stocks.size() - updated;
        return ResponseDTO.okMsg("知兔股票清单同步完成：新增" + inserted + "只，更新" + updated + "只；本次使用1次免费额度");
    }

    private void refresh(QuantSecurityEntity security, List<String> warnings) {
        if (!client.isConfigured()) {
            warnings.add(config.isEnabled() ? "尚未配置知兔Token" : "知兔数据源未启用");
            return;
        }
        safeRefresh(security, QUOTE, config.getQuoteCacheSeconds(),
                () -> client.getRealtimeQuote(security.getCode()), warnings);
        safeRefresh(security, INTRADAY_DAILY_K, config.getIntradayKCacheSeconds(),
                () -> client.getIntradayDailyK(security.getSymbol()), warnings);
        safeRefresh(security, PROFILE, config.getProfileCacheHours() * 3600L,
                () -> client.getCompanyProfile(security.getCode()), warnings);
        safeRefresh(security, FINANCIAL, config.getFinancialCacheHours() * 3600L,
                () -> client.getFinancialRatios(security.getSymbol()), warnings);
        LocalDate start = earliestKlineDate(security.getSecurityId());
        safeRefresh(security, LIMIT_PRICE, config.getLimitPriceCacheHours() * 3600L,
                () -> client.getLimitPrices(security.getSymbol(), start, LocalDate.now()), warnings);
        limitPriceLookup.evict(security.getSecurityId());
    }

    /**
     * 强制更新一项适合持久缓存的知兔资料，供每日剩余额度批量任务调用。
     * 实时行情和盘中日K不进入批量任务，避免分钟级缓存挤占免费额度。
     */
    public boolean refreshPersistentData(Long securityId, String dataType) {
        QuantSecurityEntity security = requireStock(securityId);
        if (!client.isConfigured()) {
            throw new BusinessException(config.isEnabled() ? "尚未配置知兔Token" : "知兔数据源未启用");
        }
        List<String> warnings = new ArrayList<>();
        if (PROFILE.equals(dataType)) {
            return safeRefresh(security, PROFILE, config.getProfileCacheHours() * 3600L,
                    () -> client.getCompanyProfile(security.getCode()), warnings);
        }
        if (FINANCIAL.equals(dataType)) {
            return safeRefresh(security, FINANCIAL, config.getFinancialCacheHours() * 3600L,
                    () -> client.getFinancialRatios(security.getSymbol()), warnings);
        }
        if (LIMIT_PRICE.equals(dataType)) {
            boolean refreshed = safeRefresh(security, LIMIT_PRICE, config.getLimitPriceCacheHours() * 3600L,
                    () -> client.getLimitPrices(security.getSymbol(), earliestKlineDate(securityId), LocalDate.now()), warnings);
            if (refreshed) limitPriceLookup.evict(securityId);
            return refreshed;
        }
        throw new BusinessException("不支持批量更新的数据类型：" + dataType);
    }

    private boolean safeRefresh(QuantSecurityEntity security, String dataType, long ttlSeconds,
                                Supplier<JSONObject> request, List<String> warnings) {
        try {
            JSONObject payload = request.get();
            QuantExternalDataCacheEntity cache = new QuantExternalDataCacheEntity();
            LocalDateTime now = LocalDateTime.now();
            cache.setProvider(PROVIDER);
            cache.setDataType(dataType);
            cache.setSecurityId(security.getSecurityId());
            cache.setSymbol(security.getSymbol());
            cache.setPayloadJson(payload.toJSONString());
            cache.setFetchedAt(now);
            cache.setExpiresAt(now.plusSeconds(Math.max(1, ttlSeconds)));
            cache.setUpdateTime(now);
            cacheDao.upsert(cache);
            if (PROFILE.equals(dataType)) {
                ZhituCompanyProfileVO profile = parseProfile(payload);
                securityMasterDataService.updateIndustryFromZhitu(security.getSecurityId(), profile.getIndustry(), profile.getConcepts());
            }
            if (FINANCIAL.equals(dataType)) {
                financialMetricService.upsertZhituMetrics(security.getSecurityId(), cachedIndustry(security.getSecurityId()),
                        now, parseFinancials(payload));
            }
            return true;
        } catch (RuntimeException e) {
            String message = StringUtils.abbreviate(StringUtils.defaultIfBlank(e.getMessage(), "请求失败"), 500);
            try { cacheDao.markError(PROVIDER, dataType, security.getSymbol(), message); }
            catch (RuntimeException ignored) { log.debug("记录知兔失败状态未成功", ignored); }
            warnings.add(dataTypeLabel(dataType) + "更新失败：" + message);
            return false;
        }
    }

    private ZhituStockDataVO buildBundle(QuantSecurityEntity security, List<String> warnings) {
        ZhituStockDataVO result = new ZhituStockDataVO();
        result.setEnabled(config.isEnabled());
        result.setConfigured(client.isConfigured());
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        result.setDailyLimit(config.getDailyLimit());
        if (!config.isEnabled()) {
            result.setUsedToday(0);
            result.setRemainingToday(config.getDailyLimit());
            result.getWarnings().addAll(warnings);
            return result;
        }
        int used = quotaService.usedToday();
        result.setUsedToday(used);
        result.setRemainingToday(Math.max(0, config.getDailyLimit() - used));
        result.getWarnings().addAll(warnings);
        for (QuantExternalDataCacheEntity cache : listCaches(security.getSecurityId())) {
            try {
                JSONObject payload = JSONObject.parseObject(cache.getPayloadJson());
                if (QUOTE.equals(cache.getDataType())) {
                    result.setRealtimeQuote(parseQuote(payload));
                    result.setQuoteFetchedAt(cache.getFetchedAt());
                } else if (INTRADAY_DAILY_K.equals(cache.getDataType())) {
                    result.setIntradayDailyK(parseIntradayDailyK(payload));
                    result.setIntradayDailyKFetchedAt(cache.getFetchedAt());
                } else if (PROFILE.equals(cache.getDataType())) {
                    result.setCompanyProfile(parseProfile(payload));
                    result.setProfileFetchedAt(cache.getFetchedAt());
                } else if (FINANCIAL.equals(cache.getDataType())) {
                    result.setFinancialMetrics(parseFinancials(payload));
                    result.setFinancialFetchedAt(cache.getFetchedAt());
                } else if (LIMIT_PRICE.equals(cache.getDataType())) {
                    List<ZhituLimitPriceVO> limits = parseLimitPrices(payload);
                    result.setLimitPriceCount(limits.size());
                    result.setRecentLimitPrices(new ArrayList<>(limits.subList(0, Math.min(20, limits.size()))));
                    result.setLimitPriceFetchedAt(cache.getFetchedAt());
                }
                if (cache.getExpiresAt() != null && cache.getExpiresAt().isBefore(LocalDateTime.now())) {
                    result.getWarnings().add(dataTypeLabel(cache.getDataType()) + "缓存已到刷新时间，仍保留旧值供核对");
                }
                if (StringUtils.isNotBlank(cache.getLastError())) {
                    result.getWarnings().add(dataTypeLabel(cache.getDataType()) + "最近一次更新失败：" + cache.getLastError());
                }
            } catch (RuntimeException e) {
                result.getWarnings().add(dataTypeLabel(cache.getDataType()) + "缓存格式无法识别");
            }
        }
        result.setHasData(result.getRealtimeQuote() != null || result.getIntradayDailyK() != null || result.getCompanyProfile() != null
                || !result.getFinancialMetrics().isEmpty() || !result.getRecentLimitPrices().isEmpty());
        result.getWarnings().add("财务评分只读取信号日之前已披露的报告；盘中日K未收盘，仅用于图表展示");
        return result;
    }

    private List<QuantExternalDataCacheEntity> listCaches(Long securityId) {
        return cacheDao.selectList(new LambdaQueryWrapper<QuantExternalDataCacheEntity>()
                .eq(QuantExternalDataCacheEntity::getProvider, PROVIDER)
                .eq(QuantExternalDataCacheEntity::getSecurityId, securityId));
    }

    private ZhituRealtimeQuoteVO parseQuote(JSONObject row) {
        ZhituRealtimeQuoteVO vo = new ZhituRealtimeQuoteVO();
        vo.setQuoteTime(parseDateTime(row.getString("t")));
        vo.setLastPrice(decimal(row, "p"));
        vo.setChangePct(decimal(row, "pc"));
        vo.setChangeAmount(decimal(row, "ud"));
        vo.setVolume(decimal(row, "v"));
        vo.setAmount(decimal(row, "cje"));
        vo.setAmplitudePct(decimal(row, "zf"));
        vo.setTurnoverRate(decimal(row, "hs"));
        vo.setPeRatio(decimal(row, "pe"));
        vo.setPbRatio(decimal(row, "sjl"));
        vo.setVolumeRatio(decimal(row, "lb"));
        vo.setOpenPrice(decimal(row, "o"));
        vo.setHighPrice(decimal(row, "h"));
        vo.setLowPrice(decimal(row, "l"));
        vo.setPrevClose(decimal(row, "yc"));
        vo.setTotalMarketValue(decimal(row, "sz"));
        vo.setFloatMarketValue(decimal(row, "lt"));
        vo.setChange60Pct(decimal(row, "zdf60"));
        vo.setChangeYearPct(decimal(row, "zdfnc"));
        return vo;
    }

    ZhituIntradayDailyKVO parseIntradayDailyK(JSONObject root) {
        JSONArray rows = values(root);
        JSONObject row = rows.isEmpty() ? root : rows.getJSONObject(0);
        if (row == null) return null;
        ZhituIntradayDailyKVO vo = new ZhituIntradayDailyKVO();
        vo.setTradeDate(firstDate(row, "t", "d", "date"));
        vo.setOpenPrice(firstDecimal(row, "o", "open"));
        vo.setHighPrice(firstDecimal(row, "h", "high"));
        vo.setLowPrice(firstDecimal(row, "l", "low"));
        vo.setClosePrice(firstDecimal(row, "c", "close"));
        if (vo.getClosePrice() == null) vo.setClosePrice(decimal(row, "p"));
        vo.setPrevClose(firstDecimal(row, "yc", "pc"));
        vo.setVolume(firstDecimal(row, "v", "volume"));
        vo.setAmount(firstDecimal(row, "cje", "amount"));
        if (vo.getAmount() == null) vo.setAmount(decimal(row, "e"));
        if (vo.getTradeDate() == null || vo.getOpenPrice() == null || vo.getHighPrice() == null
                || vo.getLowPrice() == null || vo.getClosePrice() == null) return null;
        return vo;
    }

    private ZhituCompanyProfileVO parseProfile(JSONObject row) {
        ZhituCompanyProfileVO vo = new ZhituCompanyProfileVO();
        vo.setCompanyName(clean(row.getString("name")));
        vo.setEnglishName(clean(row.getString("ename")));
        vo.setMarketName(clean(row.getString("market")));
        vo.setListingDate(parseDate(row.getString("ldate")));
        vo.setIndustry(clean(row.getString("instype")));
        vo.setEnterpriseType(clean(row.getString("organ")));
        vo.setWebsite(clean(row.getString("site")));
        vo.setRegisteredAddress(clean(row.getString("addr")));
        vo.setBusinessScope(clean(row.getString("bscope")));
        vo.setConcepts(clean(row.getString("idea")));
        vo.setDescription(clean(row.getString("desc")));
        return vo;
    }

    private List<ZhituFinancialMetricVO> parseFinancials(JSONObject root) {
        List<ZhituFinancialMetricVO> result = new ArrayList<>();
        JSONArray rows = values(root);
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            ZhituFinancialMetricVO vo = new ZhituFinancialMetricVO();
            vo.setReportDate(parseDate(row.getString("jzrq")));
            vo.setDisclosureDate(parseDate(row.getString("plrq")));
            vo.setRoePct(firstDecimal(row, "jqjzcsyl", "jzcsyl"));
            vo.setRevenueGrowthPct(decimal(row, "zyyrsrzz"));
            vo.setNetProfitGrowthPct(decimal(row, "jlrzz"));
            vo.setGrossMarginPct(decimal(row, "mlv"));
            vo.setNetMarginPct(decimal(row, "jlv"));
            vo.setDebtRatioPct(decimal(row, "zcfzl"));
            vo.setOperatingCashRevenueRatio(decimal(row, "xsxjlyysr"));
            result.add(vo);
        }
        result.sort(Comparator.comparing(ZhituFinancialMetricVO::getReportDate,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    private List<ZhituLimitPriceVO> parseLimitPrices(JSONObject root) {
        List<ZhituLimitPriceVO> result = new ArrayList<>();
        JSONArray rows = values(root);
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            LocalDate date = parseDate(row.getString("t"));
            BigDecimal upper = decimal(row, "h");
            BigDecimal lower = decimal(row, "l");
            if (date == null || upper == null || lower == null) continue;
            ZhituLimitPriceVO vo = new ZhituLimitPriceVO();
            vo.setTradeDate(date);
            vo.setUpperLimitPrice(upper);
            vo.setLowerLimitPrice(lower);
            result.add(vo);
        }
        result.sort(Comparator.comparing(ZhituLimitPriceVO::getTradeDate).reversed());
        return result;
    }

    private QuantSecurityEntity requireStock(Long securityId) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null || Boolean.TRUE.equals(security.getDeletedFlag())) throw new BusinessException("标的不存在");
        if (!"STOCK".equalsIgnoreCase(security.getSecurityType())) throw new BusinessException("知兔公司和财务接口当前仅支持A股股票");
        return security;
    }

    private LocalDate earliestKlineDate(Long securityId) {
        QuantDailyQuoteEntity first = dailyQuoteDao.selectOne(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, securityId)
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate).last("LIMIT 1"));
        return first == null || first.getTradeDate() == null ? LocalDate.now().minusYears(6) : first.getTradeDate();
    }

    private JSONArray values(JSONObject root) {
        JSONArray values = root.getJSONArray("value");
        return values == null ? new JSONArray() : values;
    }

    private BigDecimal decimal(JSONObject row, String key) {
        Object value = row.get(key);
        if (value == null || StringUtils.isBlank(value.toString()) || "-".equals(value.toString()) || "--".equals(value.toString())) return null;
        try { return new BigDecimal(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    private BigDecimal firstDecimal(JSONObject row, String first, String second) {
        BigDecimal value = decimal(row, first);
        return value == null ? decimal(row, second) : value;
    }

    private LocalDate parseDate(String value) {
        if (StringUtils.isBlank(value) || "-".equals(value) || "--".equals(value)) return null;
        String date = value.trim();
        try { return LocalDate.parse(date.length() >= 10 ? date.substring(0, 10) : date); }
        catch (DateTimeParseException ignored) {
            try { return LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE); }
            catch (DateTimeParseException ignoredAgain) { return null; }
        }
    }

    private LocalDate firstDate(JSONObject row, String first, String second, String third) {
        LocalDate value = parseDate(row.getString(first));
        if (value == null) value = parseDate(row.getString(second));
        return value == null ? parseDate(row.getString(third)) : value;
    }

    private String cachedIndustry(Long securityId) {
        for (QuantExternalDataCacheEntity cache : listCaches(securityId)) {
            if (!PROFILE.equals(cache.getDataType()) || StringUtils.isBlank(cache.getPayloadJson())) continue;
            try { return parseProfile(JSONObject.parseObject(cache.getPayloadJson())).getIndustry(); }
            catch (RuntimeException ignored) { return null; }
        }
        return null;
    }

    private LocalDateTime parseDateTime(String value) {
        if (StringUtils.isBlank(value)) return null;
        try { return LocalDateTime.parse(value, DATE_TIME); }
        catch (DateTimeParseException ignored) { return null; }
    }

    private String clean(String value) {
        return StringUtils.isBlank(value) || "-".equals(value) || "--".equals(value) ? null : value.trim();
    }

    private String normalizeSymbol(String raw, String market) {
        String symbol = StringUtils.trimToEmpty(raw).toUpperCase();
        if (symbol.contains(".")) return symbol;
        return symbol + "." + StringUtils.defaultIfBlank(market, "SZ").toUpperCase();
    }

    private boolean isAshare(String symbol) {
        if (StringUtils.isBlank(symbol) || !symbol.contains(".")) return false;
        String code = symbol.substring(0, symbol.indexOf('.'));
        String market = symbol.substring(symbol.indexOf('.') + 1);
        if ("SH".equals(market)) return code.matches("60[0135]\\d{3}|68[89]\\d{3}");
        if ("SZ".equals(market)) return code.matches("00[0123]\\d{3}|30[01]\\d{3}");
        return false;
    }

    String dataTypeLabel(String dataType) {
        if (QUOTE.equals(dataType)) return "实时行情";
        if (INTRADAY_DAILY_K.equals(dataType)) return "盘中日K";
        if (PROFILE.equals(dataType)) return "公司详情";
        if (FINANCIAL.equals(dataType)) return "财务指标";
        if (LIMIT_PRICE.equals(dataType)) return "历史涨跌停";
        return dataType;
    }
}
