package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityMarketCapSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantMarketCapHistoryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 手动触发的评分日市值持久化；不会跟随日K同步自动执行。 */
@Service
public class QuantMarketCapSnapshotService {
    private static final int UPSERT_BATCH_SIZE = 300;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityMarketCapSnapshotDao marketCapSnapshotDao;
    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;

    public int syncSecurity(Long securityId, Integer count, boolean forceRefresh) {
        QuantSecurityEntity security = securityId == null ? null : securityDao.selectById(securityId);
        if (security == null || !"STOCK".equalsIgnoreCase(security.getSecurityType())) {
            throw new BusinessException("仅支持同步已存在的股票市值历史");
        }
        int safeCount = Math.max(1, Math.min(count == null ? 1500 : count, 5000));
        QuantMarketCapHistoryDTO history = akshareSecurityDataClient.getMarketCapHistory(
                security.getSymbol(), safeCount, forceRefresh);
        List<QuantSecurityMarketCapSnapshotEntity> rows = convert(securityId, history);
        if (rows.isEmpty()) throw new BusinessException("数据源未返回可靠的评分日市值快照");
        int affected = 0;
        for (int from = 0; from < rows.size(); from += UPSERT_BATCH_SIZE) {
            affected += marketCapSnapshotDao.upsertBatch(
                    rows.subList(from, Math.min(rows.size(), from + UPSERT_BATCH_SIZE)));
        }
        return affected;
    }

    List<QuantSecurityMarketCapSnapshotEntity> convert(Long securityId, QuantMarketCapHistoryDTO history) {
        List<QuantSecurityMarketCapSnapshotEntity> result = new ArrayList<>();
        if (securityId == null || history == null || history.getItems() == null) return result;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        for (QuantMarketCapHistoryDTO.MarketCapItem item : history.getItems()) {
            if (item == null || item.getTradeDate() == null || item.getShareEffectiveDate() == null
                    || item.getShareEffectiveDate().isAfter(item.getTradeDate())
                    || !"RAW".equalsIgnoreCase(StringUtils.trimToEmpty(item.getPriceBasis()))
                    || item.getTotalShares() == null || item.getTotalShares().signum() <= 0
                    || item.getRawClosePrice() == null || item.getRawClosePrice().signum() <= 0
                    || item.getTotalMarketValue() == null || item.getTotalMarketValue().signum() <= 0) continue;
            QuantSecurityMarketCapSnapshotEntity row = new QuantSecurityMarketCapSnapshotEntity();
            row.setSecurityId(securityId);
            row.setTradeDate(item.getTradeDate());
            row.setShareEffectiveDate(item.getShareEffectiveDate());
            row.setTotalShares(item.getTotalShares());
            row.setFloatShares(item.getFloatShares());
            row.setRawClosePrice(item.getRawClosePrice());
            row.setTotalMarketValue(item.getTotalMarketValue());
            row.setFloatMarketValue(item.getFloatMarketValue());
            row.setDataSource(StringUtils.defaultIfBlank(history.getSource(), "AKShare"));
            row.setPriceBasis("RAW");
            row.setReliableFlag(Boolean.TRUE.equals(item.getReliableFlag())
                    && item.getFloatShares() != null && item.getFloatShares().signum() > 0
                    && item.getFloatMarketValue() != null && item.getFloatMarketValue().signum() > 0);
            row.setQualityMessage(item.getQualityMessage());
            row.setSourceFetchTime(now);
            row.setCreateTime(now);
            row.setUpdateTime(now);
            result.add(row);
        }
        return result;
    }
}
