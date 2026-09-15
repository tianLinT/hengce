package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 日 K 短事务持久化，事务内不执行任何远程行情请求。 */
@Service
public class QuantKlinePersistenceService {

    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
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


        LocalDate earliestDate = completedKlines.stream().map(TickFlowKlineDTO::getTradeDate)
                .filter(item -> item != null).min(LocalDate::compareTo).orElse(null);
        LocalDate latestDate = completedKlines.stream().map(TickFlowKlineDTO::getTradeDate)
                .filter(item -> item != null).max(LocalDate::compareTo).orElse(null);
        return new KlineSyncResultDTO(klines.size(), completedKlines.size(), earliestDate, latestDate,
                null, null);
    }

    /**
     * 将多只标的的日K合并到同一个短事务中，避免每只标的单独发起写库请求。
     * 远程请求在事务外完成，批次失败时由上层按批次重试。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<Long, KlineSyncResultDTO> persistBatch(List<BatchItem> items) {
        Map<Long, List<TickFlowKlineDTO>> completedBySecurity = new LinkedHashMap<>();
        Map<Long, Integer> returnedBySecurity = new LinkedHashMap<>();
        List<QuantDailyQuoteEntity> entities = new ArrayList<>();
        for (BatchItem item : items) {
            List<TickFlowKlineDTO> klines = item.getKlines() == null ? new ArrayList<>() : item.getKlines();
            List<TickFlowKlineDTO> completed = klines.stream()
                    .filter(kline -> dataQualityService.isCompletedDailyK(kline.getTradeDate()))
                    .collect(Collectors.toList());
            completedBySecurity.put(item.getSecurityId(), completed);
            returnedBySecurity.put(item.getSecurityId(), klines.size());
            entities.addAll(toEntities(item.getSecurityId(), item.getAdjustType(), completed));
        }
        for (int from = 0; from < entities.size(); from += QuantKlineSyncConstants.DATABASE_BATCH_SIZE) {
            dailyQuoteDao.upsertBatch(entities.subList(from,
                    Math.min(from + QuantKlineSyncConstants.DATABASE_BATCH_SIZE, entities.size())));
        }

        Map<Long, KlineSyncResultDTO> resultMap = new LinkedHashMap<>();
        for (BatchItem item : items) {
            List<TickFlowKlineDTO> completed = completedBySecurity.get(item.getSecurityId());
            LocalDate earliestDate = completed.stream().map(TickFlowKlineDTO::getTradeDate)
                    .filter(date -> date != null).min(LocalDate::compareTo).orElse(null);
            LocalDate latestDate = completed.stream().map(TickFlowKlineDTO::getTradeDate)
                    .filter(date -> date != null).max(LocalDate::compareTo).orElse(null);
            resultMap.put(item.getSecurityId(), new KlineSyncResultDTO(
                    returnedBySecurity.get(item.getSecurityId()), completed.size(), earliestDate, latestDate,
                    null, null));
        }
        return resultMap;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    public static class BatchItem {
        private Long securityId;
        private String adjustType;
        private List<TickFlowKlineDTO> klines;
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

