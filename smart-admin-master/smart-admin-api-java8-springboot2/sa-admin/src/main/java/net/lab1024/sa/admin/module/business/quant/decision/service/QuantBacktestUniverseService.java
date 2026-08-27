package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorHeatVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.BacktestUniverseSelectionDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.SecurityIndustryDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BatchBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BacktestIndustryOptionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 批量回测股票池筛选及可复现分层抽样服务。 */
@Service
public class QuantBacktestUniverseService {

    private static final Logger log = LoggerFactory.getLogger(QuantBacktestUniverseService.class);
    private static final int SECTOR_CONSTITUENT_LIMIT = 5000;
    private static final int INDUSTRY_CACHE_MINUTES = 30;
    private static final String LOCAL_INDUSTRY_CODE_PREFIX = "LOCAL_INDUSTRY:";
    private static final String TECHNOLOGY_GROUP_CODE = "TECH_GROUP";
    private static final String TECHNOLOGY_GROUP_NAME = "科技相关（半导体/软件/通信/电子）";
    private static final String[] TECHNOLOGY_INDUSTRY_KEYWORDS = {
            "半导体", "软件", "计算机", "通信", "电子", "互联网", "游戏", "光学光电子"
    };

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantFinancialMetricDao financialMetricDao;
    @Resource
    private EastmoneyAnalysisClient analysisClient;

    private volatile List<SectorHeatVO> industryCache = Collections.emptyList();
    private volatile LocalDateTime industryCacheExpireTime;
    private final Map<String, SectorMemberCache> sectorMemberCache = new ConcurrentHashMap<>();

    /** 返回前端行业筛选下拉框所需的当前行业板块。 */
    public List<BacktestIndustryOptionVO> listIndustryOptions() {
        List<BacktestIndustryOptionVO> result = industries().stream()
                .map(item -> new BacktestIndustryOptionVO(item.getSectorCode(), item.getSectorName()))
                .filter(item -> StringUtils.isNotBlank(item.getSectorCode()) && StringUtils.isNotBlank(item.getSectorName()))
                .sorted(Comparator.comparing(BacktestIndustryOptionVO::getSectorName))
                .collect(Collectors.toList());
        result.add(0, new BacktestIndustryOptionVO(TECHNOLOGY_GROUP_CODE, TECHNOLOGY_GROUP_NAME));
        return result;
    }

    /** 根据表单构造行业范围，并从全部合格标的中进行确定性比例分层抽样。 */
    public BacktestUniverseSelectionDTO select(BatchBacktestForm form) {
        String securityType = StringUtils.defaultIfBlank(form.getSecurityType(), "ALL");
        int limit = form.getLimit() == null ? 100 : form.getLimit();
        List<QuantSecurityEntity> eligible = securityDao.selectBacktestUniverse(securityType);
        List<QuantSecurityEntity> listed = securityDao.selectListedSecurities(securityType);
        Map<Long, String> industryById = localIndustryMap();
        List<String> sectorCodes = normalizeCodes(form.getIndustrySectorCodes());
        String industryScope = "全部行业";
        boolean localIndustryScope = false;

        if (!sectorCodes.isEmpty()) {
            if ("ETF".equals(securityType)) {
                throw new BusinessException("ETF不适用股票行业筛选，请选择全部行业或改选A股");
            }
            IndustryMembers members = loadIndustryMembers(sectorCodes, listed, industryById);
            localIndustryScope = members.isLocalOnly();
            eligible = filterMembers(eligible, members.getSymbols());
            listed = filterMembers(listed, members.getSymbols());
            industryById.putAll(resolveSelectedIndustries(eligible, members.getIndustrySymbols()));
            industryScope = String.join("、", members.getIndustryNames());
        }

        if (eligible.isEmpty()) {
            throw new BusinessException(sectorCodes.isEmpty()
                    ? "当前范围没有数据质量完整且日K不少于61天的标的"
                    : "所选行业没有可回测标的，请先在标的中心同步这些股票的完整日K");
        }
        List<QuantSecurityEntity> selected = QuantBacktestUniverseSampler.sample(eligible, industryById, limit);
        BacktestUniverseSelectionDTO result = new BacktestUniverseSelectionDTO();
        result.setSecurities(selected);
        result.setEligibleCount(eligible.size());
        result.setDataExcludedCount(Math.max(0, listed.size() - eligible.size()));
        result.setIndustryScope(industryScope);
        String scopeSource = sectorCodes.isEmpty() ? "本地最新行业归属" : (localIndustryScope ? "本地主数据行业归属" : "公开行业成分");
        result.setSelectionNote(eligible.size() <= limit
                ? industryScope + "共有" + eligible.size() + "只合格标的，本次全部回测（行业依据：" + scopeSource + "）"
                : industryScope + "共有" + eligible.size() + "只合格标的，按类型/市场/行业比例分层并在层内按代码均匀选取"
                + selected.size() + "只；不使用随机数或当前策略评分，相同条件可复现（行业依据：" + scopeSource + "）");
        return result;
    }

    private Map<Long, String> localIndustryMap() {
        Map<Long, String> result = new HashMap<>();
        for (SecurityIndustryDTO row : financialMetricDao.selectLatestIndustries()) {
            if (row.getSecurityId() != null && StringUtils.isNotBlank(row.getIndustryName())) {
                result.put(row.getSecurityId(), row.getIndustryName());
            }
        }
        return result;
    }

    private IndustryMembers loadIndustryMembers(List<String> sectorCodes,
                                                List<QuantSecurityEntity> listed,
                                                Map<Long, String> industryById) {
        Map<String, SectorHeatVO> options = industries().stream()
                .collect(Collectors.toMap(SectorHeatVO::getSectorCode, Function.identity(), (a, b) -> a));
        Set<String> symbols = new HashSet<>();
        Map<String, Set<String>> industrySymbols = new LinkedHashMap<>();
        List<String> industryNames = new ArrayList<>();
        boolean externalUsed = false;
        boolean localUsed = false;
        for (String code : sectorCodes) {
            if (TECHNOLOGY_GROUP_CODE.equals(code)) {
                List<SectorHeatVO> technologySectors = options.values().stream()
                        .filter(item -> isTechnologyIndustry(item.getSectorName()))
                        .sorted(Comparator.comparing(SectorHeatVO::getSectorName))
                        .collect(Collectors.toList());
                for (SectorHeatVO sector : technologySectors) {
                    addSectorMembers(sector, listed, industryById, symbols, industrySymbols);
                    if (isLocalIndustryCode(sector.getSectorCode())) localUsed = true;
                    else externalUsed = true;
                }
                industryNames.add(TECHNOLOGY_GROUP_NAME);
                continue;
            }
            SectorHeatVO sector = options.get(code);
            if (sector == null) throw new BusinessException("行业板块不存在或已失效：" + code);
            addSectorMembers(sector, listed, industryById, symbols, industrySymbols);
            if (isLocalIndustryCode(sector.getSectorCode())) localUsed = true;
            else externalUsed = true;
            industryNames.add(sector.getSectorName());
        }
        return new IndustryMembers(symbols, industrySymbols, industryNames, localUsed && !externalUsed);
    }

    private void addSectorMembers(SectorHeatVO sector,
                                  List<QuantSecurityEntity> listed,
                                  Map<Long, String> industryById,
                                  Set<String> symbols,
                                  Map<String, Set<String>> industrySymbols) {
        if (industrySymbols.containsKey(sector.getSectorName())) return;
        Set<String> currentSymbols = isLocalIndustryCode(sector.getSectorCode())
                ? localIndustrySymbols(sector.getSectorName(), listed, industryById)
                : sectorSymbols(sector);
        symbols.addAll(currentSymbols);
        industrySymbols.put(sector.getSectorName(), currentSymbols);
    }

    private Set<String> sectorSymbols(SectorHeatVO sector) {
        LocalDateTime now = LocalDateTime.now();
        SectorMemberCache cached = sectorMemberCache.get(sector.getSectorCode());
        if (cached != null && now.isBefore(cached.getExpireTime())) return cached.getSymbols();
        Set<String> loaded = analysisClient
                .getSectorSecurities(sector.getSectorCode(), sector.getSectorName(), SECTOR_CONSTITUENT_LIMIT)
                .stream().map(ThemeSecurityVO::getSymbol).filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Set<String> immutable = Collections.unmodifiableSet(new HashSet<>(loaded));
        sectorMemberCache.put(sector.getSectorCode(), new SectorMemberCache(immutable, now.plusMinutes(INDUSTRY_CACHE_MINUTES)));
        return immutable;
    }

    private Set<String> localIndustrySymbols(String industryName,
                                             List<QuantSecurityEntity> listed,
                                             Map<Long, String> industryById) {
        if (StringUtils.isBlank(industryName)) return Collections.emptySet();
        return listed.stream()
                .filter(item -> industryName.equals(resolveLocalIndustryName(item, industryById)))
                .map(QuantSecurityEntity::getSymbol)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
    }

    private String resolveLocalIndustryName(QuantSecurityEntity security, Map<Long, String> industryById) {
        String industryName = StringUtils.trimToNull(security.getIndustryName());
        if (industryName != null) return industryName;
        return StringUtils.trimToNull(industryById.get(security.getSecurityId()));
    }

    private boolean isTechnologyIndustry(String industryName) {
        if (StringUtils.isBlank(industryName)) return false;
        for (String keyword : TECHNOLOGY_INDUSTRY_KEYWORDS) {
            if (industryName.contains(keyword)) return true;
        }
        return false;
    }

    private boolean isLocalIndustryCode(String sectorCode) {
        return StringUtils.startsWith(sectorCode, LOCAL_INDUSTRY_CODE_PREFIX);
    }

    private Map<Long, String> resolveSelectedIndustries(List<QuantSecurityEntity> securities,
                                                         Map<String, Set<String>> industrySymbols) {
        Map<Long, String> result = new HashMap<>();
        for (QuantSecurityEntity security : securities) {
            List<String> names = industrySymbols.entrySet().stream()
                    .filter(entry -> entry.getValue().contains(security.getSymbol()))
                    .map(Map.Entry::getKey).sorted().collect(Collectors.toList());
            if (!names.isEmpty()) result.put(security.getSecurityId(), String.join("/", names));
        }
        return result;
    }

    private List<QuantSecurityEntity> filterMembers(List<QuantSecurityEntity> source, Set<String> symbols) {
        return source.stream().filter(item -> symbols.contains(item.getSymbol())).collect(Collectors.toList());
    }

    private List<String> normalizeCodes(List<String> source) {
        if (source == null) return Collections.emptyList();
        return source.stream().filter(StringUtils::isNotBlank).map(String::trim).distinct().collect(Collectors.toList());
    }

    private List<SectorHeatVO> industries() {
        LocalDateTime now = LocalDateTime.now();
        if (!industryCache.isEmpty() && industryCacheExpireTime != null && now.isBefore(industryCacheExpireTime)) {
            return industryCache;
        }
        synchronized (this) {
            now = LocalDateTime.now();
            if (!industryCache.isEmpty() && industryCacheExpireTime != null && now.isBefore(industryCacheExpireTime)) {
                return industryCache;
            }
            List<SectorHeatVO> loaded;
            try {
                loaded = analysisClient.getAllSectors().stream()
                        .filter(item -> "行业".equals(item.getSectorType()))
                        .filter(item -> StringUtils.isNotBlank(item.getSectorCode()) && StringUtils.isNotBlank(item.getSectorName()))
                        .collect(Collectors.toList());
            } catch (RuntimeException ex) {
                log.warn("Backtest industry options fallback to local industries because sector service failed: {}", ex.getMessage());
                loaded = Collections.emptyList();
            }
            if (loaded.isEmpty()) {
                loaded = localIndustryOptions();
            }
            industryCache = Collections.unmodifiableList(new ArrayList<>(loaded));
            industryCacheExpireTime = now.plusMinutes(INDUSTRY_CACHE_MINUTES);
            return industryCache;
        }
    }

    private List<SectorHeatVO> localIndustryOptions() {
        List<String> names = new ArrayList<>();
        try {
            names.addAll(securityDao.selectLocalStockIndustries());
        } catch (RuntimeException ex) {
            log.warn("Load local industries from t_quant_security failed: {}", ex.getMessage());
        }
        if (names.isEmpty()) {
            names.addAll(financialMetricDao.selectLatestIndustries().stream()
                    .map(SecurityIndustryDTO::getIndustryName)
                    .filter(StringUtils::isNotBlank)
                    .distinct()
                    .collect(Collectors.toList()));
        }
        return names.stream()
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .distinct()
                .sorted()
                .map(name -> {
                    SectorHeatVO vo = new SectorHeatVO();
                    vo.setSectorCode(LOCAL_INDUSTRY_CODE_PREFIX + name);
                    vo.setSectorName(name);
                    vo.setSectorType("行业");
                    return vo;
                })
                .collect(Collectors.toList());
    }

    private static final class SectorMemberCache {
        private final Set<String> symbols;
        private final LocalDateTime expireTime;

        private SectorMemberCache(Set<String> symbols, LocalDateTime expireTime) {
            this.symbols = symbols;
            this.expireTime = expireTime;
        }

        private Set<String> getSymbols() { return symbols; }
        private LocalDateTime getExpireTime() { return expireTime; }
    }

    private static final class IndustryMembers {
        private final Set<String> symbols;
        private final Map<String, Set<String>> industrySymbols;
        private final List<String> industryNames;
        private final boolean localOnly;

        private IndustryMembers(Set<String> symbols, Map<String, Set<String>> industrySymbols, List<String> industryNames, boolean localOnly) {
            this.symbols = symbols;
            this.industrySymbols = industrySymbols;
            this.industryNames = industryNames;
            this.localOnly = localOnly;
        }

        private Set<String> getSymbols() { return symbols; }
        private Map<String, Set<String>> getIndustrySymbols() { return industrySymbols; }
        private List<String> getIndustryNames() { return industryNames; }
        private boolean isLocalOnly() { return localOnly; }
    }
}
