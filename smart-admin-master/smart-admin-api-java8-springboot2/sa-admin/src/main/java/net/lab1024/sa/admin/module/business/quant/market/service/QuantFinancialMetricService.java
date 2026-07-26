package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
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

    private static final String PROVIDER = "ZHITU";

    @Resource
    private QuantFinancialMetricDao financialMetricDao;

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
            entity.setProvider(PROVIDER);
            entity.setSourceFetchedAt(fetchedAt == null ? now : fetchedAt);
            entity.setUpdateTime(now);
            financialMetricDao.upsert(entity);
        }
        evict(securityId);
    }

    public void evict(Long securityId) {
        if (securityId != null) securityCache.remove(securityId);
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
