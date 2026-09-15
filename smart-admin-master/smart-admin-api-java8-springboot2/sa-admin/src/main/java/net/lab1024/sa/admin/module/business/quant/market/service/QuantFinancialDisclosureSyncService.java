package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialDisclosureDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialDisclosureBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialDisclosureEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDisclosureSyncResultVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 同步巨潮实际披露日，并修正AKShare财务摘要的保守采集日占位值。 */
@Service
public class QuantFinancialDisclosureSyncService {

    private static final String PROVIDER = "CNINFO";

    @Resource private AkshareSecurityDataClient akshareSecurityDataClient;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantFinancialDisclosureDao financialDisclosureDao;
    @Resource private QuantFinancialMetricDao financialMetricDao;
    @Resource private QuantFinancialMetricService financialMetricService;

    public QuantFinancialDisclosureSyncResultVO sync(
            LocalDate startReportDate, LocalDate endReportDate, boolean forceRefresh) {
        validateRange(startReportDate, endReportDate);
        QuantFinancialDisclosureSyncResultVO result = new QuantFinancialDisclosureSyncResultVO();
        result.setStartReportDate(startReportDate);
        result.setEndReportDate(endReportDate);
        Map<String, QuantSecurityEntity> securityByCode = new HashMap<>();
        for (QuantSecurityEntity security : securityDao.selectListedSecurities("STOCK")) {
            if (security != null && StringUtils.isNotBlank(security.getCode())) {
                securityByCode.putIfAbsent(security.getCode(), security);
            }
        }

        LocalDate reportDate = startReportDate;
        while (!reportDate.isAfter(endReportDate)) {
            result.setRequestedPeriodCount(result.getRequestedPeriodCount() + 1);
            QuantFinancialDisclosureBatchDTO batch =
                    akshareSecurityDataClient.getFinancialDisclosures(reportDate, forceRefresh);
            persistBatch(batch, reportDate, securityByCode, result);
            result.setSucceededPeriodCount(result.getSucceededPeriodCount() + 1);
            reportDate = nextQuarterEnd(reportDate);
        }
        result.setReconciledMetricCount(financialMetricDao.insertMetricsWithActualDisclosure());
        result.setRemovedPlaceholderCount(financialMetricDao.deleteMetricsWithPlaceholderDisclosure());
        financialMetricService.evictAll();
        return result;
    }

    private void persistBatch(QuantFinancialDisclosureBatchDTO batch, LocalDate reportDate,
                              Map<String, QuantSecurityEntity> securityByCode,
                              QuantFinancialDisclosureSyncResultVO result) {
        if (batch == null || batch.getItems() == null) return;
        LocalDateTime now = LocalDateTime.now();
        result.setReceivedDisclosureCount(result.getReceivedDisclosureCount() + batch.getItems().size());
        for (QuantFinancialDisclosureBatchDTO.DisclosureItem item : batch.getItems()) {
            if (item == null || item.getDisclosureDate() == null) continue;
            QuantSecurityEntity security = securityByCode.get(item.getCode());
            if (security == null) {
                result.setUnmatchedSecurityCount(result.getUnmatchedSecurityCount() + 1);
                continue;
            }
            QuantFinancialDisclosureEntity entity = new QuantFinancialDisclosureEntity();
            entity.setSecurityId(security.getSecurityId());
            entity.setReportDate(reportDate);
            entity.setDisclosureDate(item.getDisclosureDate());
            entity.setProvider(PROVIDER);
            entity.setSource(StringUtils.defaultIfBlank(batch.getSource(), "巨潮资讯预约披露"));
            entity.setSourceFetchedAt(now);
            entity.setUpdateTime(now);
            financialDisclosureDao.upsert(entity);
            result.setMatchedSecurityCount(result.getMatchedSecurityCount() + 1);
        }
        if (batch.getWarnings() != null) result.getWarnings().addAll(batch.getWarnings());
    }

    private void validateRange(LocalDate start, LocalDate end) {
        if (start == null || end == null || start.isAfter(end)) {
            throw new BusinessException("财报报告期范围无效");
        }
        if (!isQuarterEnd(start) || !isQuarterEnd(end)) {
            throw new BusinessException("开始和结束报告期必须是3月31日、6月30日、9月30日或12月31日");
        }
        int quarters = (end.getYear() - start.getYear()) * 4
                + quarter(end) - quarter(start) + 1;
        if (quarters > 24) throw new BusinessException("单次最多同步24个报告期");
    }

    private boolean isQuarterEnd(LocalDate value) {
        return value != null && value.equals(YearMonth.from(value).atEndOfMonth())
                && (value.getMonth() == Month.MARCH || value.getMonth() == Month.JUNE
                || value.getMonth() == Month.SEPTEMBER || value.getMonth() == Month.DECEMBER);
    }

    private int quarter(LocalDate value) {
        return (value.getMonthValue() - 1) / 3 + 1;
    }

    private LocalDate nextQuarterEnd(LocalDate value) {
        return YearMonth.from(value).plusMonths(3).atEndOfMonth();
    }
}
