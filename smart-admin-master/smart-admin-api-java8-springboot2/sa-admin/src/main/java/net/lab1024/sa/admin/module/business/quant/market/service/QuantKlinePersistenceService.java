package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** 日 K 短事务持久化，事务内不执行任何远程行情请求。 */
@Service
public class QuantKlinePersistenceService {

    private static final String ADJUST_FORWARD = "forward";

    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantDataQualityService dataQualityService;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public KlineSyncResultDTO persist(QuantSecurityEntity security, KlineQueryForm form,
                                      List<TickFlowKlineDTO> klines) {
        List<TickFlowKlineDTO> completedKlines = klines.stream()
                .filter(item -> dataQualityService.isCompletedDailyK(item.getTradeDate()))
                .collect(Collectors.toList());
        List<QuantDailyQuoteEntity> entities = toEntities(security.getSecurityId(), form.getAdjustType(), completedKlines);
        for (int from = 0; from < entities.size(); from += QuantKlineSyncConstants.DATABASE_BATCH_SIZE) {
            dailyQuoteDao.upsertBatch(entities.subList(from,
                    Math.min(from + QuantKlineSyncConstants.DATABASE_BATCH_SIZE, entities.size())));
        }

        QuantDataQualityEntity quality = null;
        if (ADJUST_FORWARD.equals(form.getAdjustType())) {
            quality = dataQualityService.checkSecurityLocal(security.getSecurityId());
        }
        if (form.getCount() >= QuantKlineSyncConstants.FULL_HISTORY_COUNT
                && ADJUST_FORWARD.equals(form.getAdjustType())) {
            security.setFullKlineSyncedFlag(quality != null && "COMPLETE".equals(quality.getQualityStatus()));
            security.setFullKlineSyncTime(LocalDateTime.now());
            security.setFullKlineSyncCount(quality == null ? klines.size() : quality.getActualCount());
            securityDao.updateById(security);
        }
        LocalDate earliestDate = completedKlines.stream().map(TickFlowKlineDTO::getTradeDate)
                .filter(item -> item != null).min(LocalDate::compareTo).orElse(null);
        LocalDate latestDate = completedKlines.stream().map(TickFlowKlineDTO::getTradeDate)
                .filter(item -> item != null).max(LocalDate::compareTo).orElse(null);
        return new KlineSyncResultDTO(klines.size(), completedKlines.size(), earliestDate, latestDate,
                quality == null ? null : quality.getQualityStatus(),
                quality == null ? null : quality.getProblemReason());
    }

    private List<QuantDailyQuoteEntity> toEntities(Long securityId, String adjustType,
                                                    List<TickFlowKlineDTO> klines) {
        List<QuantDailyQuoteEntity> entities = new ArrayList<>(klines.size());
        for (TickFlowKlineDTO dto : klines) {
            QuantDailyQuoteEntity entity = new QuantDailyQuoteEntity();
            entity.setSecurityId(securityId);
            entity.setTradeDate(dto.getTradeDate());
            entity.setAdjustType(adjustType);
            entity.setOpenPrice(dto.getOpenPrice());
            entity.setHighPrice(dto.getHighPrice());
            entity.setLowPrice(dto.getLowPrice());
            entity.setClosePrice(dto.getClosePrice());
            entity.setPrevClose(dto.getPrevClose());
            entity.setVolume(normalizeVolumeToShares(dto));
            entity.setAmount(dto.getAmount());
            entity.setSourceTimestamp(dto.getTimestamp());
            entities.add(entity);
        }
        return entities;
    }

    /**
     * 日K成交量统一保存为“股”。部分行情源返回“手”，可通过成交额/(成交量*收盘价)
     * 接近100识别；已经是“股”的数据该比值接近1，因此重复执行不会再次放大。
     */
    static Long normalizeVolumeToShares(TickFlowKlineDTO dto) {
        Long volume = dto == null ? null : dto.getVolume();
        BigDecimal amount = dto == null ? null : dto.getAmount();
        BigDecimal closePrice = dto == null ? null : dto.getClosePrice();
        if (volume == null || volume <= 0 || amount == null || amount.signum() <= 0
                || closePrice == null || closePrice.signum() <= 0) {
            return volume;
        }
        BigDecimal unitRatio = amount
                .divide(BigDecimal.valueOf(volume), 8, RoundingMode.HALF_UP)
                .divide(closePrice, 8, RoundingMode.HALF_UP);
        if (unitRatio.compareTo(BigDecimal.valueOf(50)) >= 0
                && unitRatio.compareTo(BigDecimal.valueOf(150)) <= 0
                && volume <= Long.MAX_VALUE / 100L) {
            return volume * 100L;
        }
        return volume;
    }
}
