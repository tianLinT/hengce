package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantAdjustFactorSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantAdjustFactorSnapshotEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 将前复权日线绝对价位转换为当日真实可交易价格，并保存当时时点快照。 */
@Service
public class QuantPriceBasisService {

    @Resource
    private QuantAdjustFactorSnapshotDao quantAdjustFactorSnapshotDao;

    public QuantAdjustFactorSnapshotEntity capture(Long securityId, LocalDate tradeDate,
            BigDecimal officialPrevClose, BigDecimal referenceAdjustedClose,
            LocalDateTime availableTime, String source) {
        if (!positive(officialPrevClose) || !positive(referenceAdjustedClose) || tradeDate == null || availableTime == null) return null;
        BigDecimal factor = officialPrevClose.divide(referenceAdjustedClose, 12, RoundingMode.HALF_UP);
        if (factor.compareTo(new BigDecimal("0.05")) < 0 || factor.compareTo(new BigDecimal("20")) > 0) return null;
        QuantAdjustFactorSnapshotEntity entity = new QuantAdjustFactorSnapshotEntity();
        entity.setSecurityId(securityId); entity.setTradeDate(tradeDate); entity.setPriceBasis("RAW");
        entity.setOfficialPrevClose(officialPrevClose); entity.setReferenceAdjustedClose(referenceAdjustedClose);
        entity.setConversionFactor(factor); entity.setAvailableTime(availableTime); entity.setDataSource(source);
        quantAdjustFactorSnapshotDao.upsert(entity);
        return find(securityId, tradeDate);
    }

    public QuantAdjustFactorSnapshotEntity find(Long securityId, LocalDate tradeDate) {
        List<QuantAdjustFactorSnapshotEntity> rows = quantAdjustFactorSnapshotDao.selectList(
                new LambdaQueryWrapper<QuantAdjustFactorSnapshotEntity>()
                        .eq(QuantAdjustFactorSnapshotEntity::getSecurityId, securityId)
                        .eq(QuantAdjustFactorSnapshotEntity::getTradeDate, tradeDate)
                        .orderByDesc(QuantAdjustFactorSnapshotEntity::getSnapshotId).last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    public BigDecimal toRaw(BigDecimal adjustedValue, QuantAdjustFactorSnapshotEntity snapshot) {
        if (adjustedValue == null || snapshot == null || !positive(snapshot.getConversionFactor())) return null;
        return adjustedValue.multiply(snapshot.getConversionFactor()).setScale(4, RoundingMode.HALF_UP);
    }

    private boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
}
