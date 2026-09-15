package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialDisclosureDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituFinancialMetricVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class QuantFinancialMetricService {

    private static final String ZHITU_PROVIDER = "ZHITU";
    private static final String AKSHARE_PROVIDER = "AKSHARE";

    @Resource
    private QuantFinancialMetricDao financialMetricDao;
    @Resource
    private QuantFinancialDisclosureDao financialDisclosureDao;

    private final Map<Long, List<QuantFinancialMetricEntity>> securityCache = new ConcurrentHashMap<>();

    public QuantFinancialMetricEntity findLatestAvailable(Long securityId, LocalDate signalDate) {
        if (securityId == null || signalDate == null) return null;
        for (QuantFinancialMetricEntity metric : metrics(securityId)) {
            if (metric.getDisclosureDate() != null && !metric.getDisclosureDate().isAfter(signalDate)) return metric;
        }
        return null;
    }

    public void upsertZhituMetrics(Long securityId, String industryName, LocalDateTime fetchedAt,
                                   List<ZhituFinancialMetricVO> metrics) {
        if (securityId == null || metrics == null) return;
        LocalDateTime now = LocalDateTime.now();
        for (ZhituFinancialMetricVO source : metrics) {
            // 没有披露日的数据不能安全参与历史评分，保留在原始缓存中但不进入标准化表。
            if (source.getReportDate() == null || source.getDisclosureDate() == null) continue;
            QuantFinancialMetricEntity entity = new QuantFinancialMetricEntity();
            entity.setSecurityId(securityId);
            entity.setReportDate(source.getReportDate());
            entity.setDisclosureDate(source.getDisclosureDate());
            entity.setRoePct(source.getRoePct());
            entity.setRevenueGrowthPct(source.getRevenueGrowthPct());
            entity.setNetProfitGrowthPct(source.getNetProfitGrowthPct());
            entity.setGrossMarginPct(source.getGrossMarginPct());
            entity.setNetMarginPct(source.getNetMarginPct());
            entity.setDebtRatioPct(source.getDebtRatioPct());
            entity.setOperatingCashRevenueRatio(source.getOperatingCashRevenueRatio());
            entity.setIndustryName(industryName);
            entity.setProvider(ZHITU_PROVIDER);
            entity.setSourceFetchedAt(fetchedAt == null ? now : fetchedAt);
            entity.setUpdateTime(now);
            financialMetricDao.upsert(entity);
        }
        evict(securityId);
    }

    /**
     * 保存AKShare财务摘要，并以首次采集日作为保守披露日。
     *
     * <p>AKShare财务摘要本身不提供公告披露日期。首次采集日虽然可能晚于真实披露日，
     * 但不会让历史回测提前看到数据，可避免未来函数。后续刷新同一报告期时沿用首次采集日。</p>
     */
    public void upsertAkshareMetrics(Long securityId, String industryName, LocalDateTime fetchedAt,
                                     List<QuantFinancialMetricEntity> metrics) {
        if (securityId == null || metrics == null || metrics.isEmpty()) return;
        LocalDateTime observedAt = fetchedAt == null ? LocalDateTime.now() : fetchedAt;
        LocalDateTime now = LocalDateTime.now();
        for (QuantFinancialMetricEntity entity : metrics) {
            if (entity == null || entity.getReportDate() == null) continue;
            QuantFinancialMetricEntity existing = financialMetricDao.selectOne(
                    new LambdaQueryWrapper<QuantFinancialMetricEntity>()
                            .eq(QuantFinancialMetricEntity::getSecurityId, securityId)
                            .eq(QuantFinancialMetricEntity::getReportDate, entity.getReportDate())
                            .eq(QuantFinancialMetricEntity::getProvider, AKSHARE_PROVIDER)
                            .orderByAsc(QuantFinancialMetricEntity::getDisclosureDate)
                            .last("LIMIT 1"));
            entity.setSecurityId(securityId);
            LocalDate actualDisclosureDate = financialDisclosureDao.findActualDisclosureDate(
                    securityId, entity.getReportDate());
            entity.setDisclosureDate(actualDisclosureDate != null ? actualDisclosureDate : existing == null
                    ? observedAt.toLocalDate() : existing.getDisclosureDate());
            entity.setIndustryName(industryName);
            entity.setProvider(AKSHARE_PROVIDER);
            entity.setSourceFetchedAt(observedAt);
            entity.setUpdateTime(now);
            financialMetricDao.upsert(entity);
            if (actualDisclosureDate != null) {
                financialMetricDao.deleteSupersededDisclosureRows(
                        securityId, entity.getReportDate(), AKSHARE_PROVIDER, actualDisclosureDate);
            }
        }
        evict(securityId);
    }
    public void evict(Long securityId) {
        if (securityId != null) securityCache.remove(securityId);
    }

    public void evictAll() {
        securityCache.clear();
    }

    private List<QuantFinancialMetricEntity> metrics(Long securityId) {
        return securityCache.computeIfAbsent(securityId, key -> {
            List<QuantFinancialMetricEntity> rows = financialMetricDao.selectList(
                    new LambdaQueryWrapper<QuantFinancialMetricEntity>()
                            .eq(QuantFinancialMetricEntity::getSecurityId, key)
                            .orderByDesc(QuantFinancialMetricEntity::getDisclosureDate)
                            .orderByDesc(QuantFinancialMetricEntity::getReportDate));
            return rows == null ? Collections.emptyList() : rows;
        });
    }
}
