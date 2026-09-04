package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantMinuteBarDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantMinuteBarEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 分钟K标准化、PIT完成状态识别和幂等持久化。 */
@Service
public class QuantMinuteBarService {

    @Resource
    private QuantMinuteBarDao quantMinuteBarDao;

    @Transactional(rollbackFor = Exception.class)
    public int persistSnapshot(RealtimeMarketSnapshotVO snapshot) {
        if (snapshot == null || snapshot.getMinuteBars() == null) return 0;
        int count = 0;
        int period = period(snapshot.getPeriod());
        LocalDateTime ingestedAt = LocalDateTime.now();
        for (MinuteKlineVO bar : snapshot.getMinuteBars()) {
            LocalDateTime barEnd = barEnd(bar);
            if (bar == null || barEnd == null) continue;
            LocalDateTime barStart = bar.getBarStart() == null ? barEnd.minusMinutes(period) : bar.getBarStart();
            if (!inSameContinuousSession(barStart, barEnd)) continue;
            boolean completed = isCompleted(snapshot, bar);
            QuantMinuteBarEntity entity = new QuantMinuteBarEntity();
            entity.setSecurityId(snapshot.getSecurityId()); entity.setTradeDate(barEnd.toLocalDate());
            entity.setBarTime(barEnd); entity.setBarStart(barStart); entity.setBarEnd(barEnd);
            entity.setEventTime(defaultTime(bar.getEventTime(), barEnd));
            entity.setAvailableTime(defaultTime(bar.getAvailableTime(), barEnd));
            entity.setIngestedAt(ingestedAt); entity.setCompletedAt(completed ? ingestedAt : null);
            entity.setPeriod(snapshot.getPeriod()); entity.setOpenPrice(bar.getOpenPrice());
            entity.setHighPrice(bar.getHighPrice()); entity.setLowPrice(bar.getLowPrice());
            entity.setClosePrice(bar.getClosePrice()); entity.setVolume(bar.getVolume()); entity.setAmount(bar.getAmount());
            entity.setPriceBasis("RAW");
            entity.setOfficialPrevClose(snapshot.getQuote() == null ? null : snapshot.getQuote().getPrevClose());
            entity.setPayloadHash(payloadHash(entity)); entity.setDataSource(snapshot.getSource());
            entity.setFetchedAt(snapshot.getFetchedAt()); entity.setCompletedFlag(completed);
            entity.setQualityStatus(qualityStatus(bar));
            count += quantMinuteBarDao.upsert(entity);
        }
        return count;
    }

    public List<MinuteKlineVO> completedBars(RealtimeMarketSnapshotVO snapshot) {
        if (snapshot == null || snapshot.getMinuteBars() == null) return new ArrayList<>();
        int period = period(snapshot.getPeriod());
        Map<LocalDateTime, MinuteKlineVO> deduplicated = new LinkedHashMap<>();
        for (MinuteKlineVO bar : snapshot.getMinuteBars()) {
            LocalDateTime barEnd = barEnd(bar);
            LocalDateTime barStart = bar == null || barEnd == null ? null
                    : (bar.getBarStart() == null ? barEnd.minusMinutes(period) : bar.getBarStart());
            if (bar != null && barEnd != null && inSameContinuousSession(barStart, barEnd)
                    && "VALID".equals(qualityStatus(bar)) && isCompleted(snapshot, bar)) {
                deduplicated.put(barEnd, bar);
            }
        }
        List<MinuteKlineVO> result = new ArrayList<>(deduplicated.values());
        result.sort(Comparator.comparing(this::barEnd));
        return result;
    }

    public List<MinuteKlineVO> list(Long securityId, LocalDate tradeDate, String period) {
        List<QuantMinuteBarEntity> entities = quantMinuteBarDao.selectList(new LambdaQueryWrapper<QuantMinuteBarEntity>()
                .eq(QuantMinuteBarEntity::getSecurityId, securityId)
                .eq(QuantMinuteBarEntity::getTradeDate, tradeDate)
                .eq(QuantMinuteBarEntity::getPeriod, period)
                .eq(QuantMinuteBarEntity::getCompletedFlag, true)
                .eq(QuantMinuteBarEntity::getQualityStatus, "VALID")
                .orderByAsc(QuantMinuteBarEntity::getBarTime));
        Map<LocalDateTime, MinuteKlineVO> deduplicated = new LinkedHashMap<>();
        for (QuantMinuteBarEntity entity : entities) {
            if (!inSameContinuousSession(entity.getBarStart(), entity.getBarEnd())) continue;
            MinuteKlineVO bar = new MinuteKlineVO();
            bar.setTime(entity.getBarEnd()); bar.setBarStart(entity.getBarStart()); bar.setBarEnd(entity.getBarEnd());
            bar.setEventTime(entity.getEventTime()); bar.setAvailableTime(entity.getAvailableTime());
            bar.setIngestedAt(entity.getIngestedAt()); bar.setCompletedAt(entity.getCompletedAt());
            bar.setOpenPrice(entity.getOpenPrice()); bar.setHighPrice(entity.getHighPrice());
            bar.setLowPrice(entity.getLowPrice()); bar.setClosePrice(entity.getClosePrice());
            bar.setVolume(entity.getVolume()); bar.setAmount(entity.getAmount());
            deduplicated.put(entity.getBarEnd(), bar);
        }
        List<MinuteKlineVO> result = new ArrayList<>(deduplicated.values());
        result.sort(Comparator.comparing(this::barEnd));
        return result;
    }

    private boolean isCompleted(RealtimeMarketSnapshotVO snapshot, MinuteKlineVO bar) {
        LocalDateTime end = barEnd(bar);
        if (end == null) return false;
        LocalDateTime reference = snapshot.getFetchedAt() == null ? LocalDateTime.now() : snapshot.getFetchedAt();
        LocalDateTime available = defaultTime(bar.getAvailableTime(), end);
        return !end.isAfter(reference) && !available.isAfter(reference);
    }

    private LocalDateTime barEnd(MinuteKlineVO bar) {
        return bar == null ? null : defaultTime(bar.getBarEnd(), bar.getTime());
    }

    private LocalDateTime defaultTime(LocalDateTime preferred, LocalDateTime fallback) {
        return preferred == null ? fallback : preferred;
    }

    private int period(String value) {
        try { return Math.max(1, Integer.parseInt(value)); } catch (Exception ignored) { return 5; }
    }

    private boolean inTradingSession(LocalTime time) {
        boolean morning = !time.isBefore(LocalTime.of(9, 30)) && !time.isAfter(LocalTime.of(11, 30));
        boolean afternoon = !time.isBefore(LocalTime.of(13, 0)) && !time.isAfter(LocalTime.of(15, 0));
        return morning || afternoon;
    }

    private boolean inSameContinuousSession(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || !start.toLocalDate().equals(end.toLocalDate()) || !start.isBefore(end)) return false;
        LocalTime startTime = start.toLocalTime();
        LocalTime endTime = end.toLocalTime();
        boolean morning = !startTime.isBefore(LocalTime.of(9, 30)) && !endTime.isAfter(LocalTime.of(11, 30));
        boolean afternoon = !startTime.isBefore(LocalTime.of(13, 0)) && !endTime.isAfter(LocalTime.of(15, 0));
        return (morning || afternoon) && inTradingSession(endTime);
    }

    private String qualityStatus(MinuteKlineVO bar) {
        if (!validPrice(bar)) return "INVALID_PRICE";
        if (bar.getVolume() != null && bar.getVolume() < 0) return "INVALID_VOLUME";
        if (bar.getAmount() != null && bar.getAmount().signum() < 0) return "INVALID_VOLUME";
        return "VALID";
    }

    private boolean validPrice(MinuteKlineVO bar) {
        return bar.getOpenPrice() != null && bar.getHighPrice() != null && bar.getLowPrice() != null && bar.getClosePrice() != null
                && bar.getOpenPrice().signum() > 0 && bar.getHighPrice().compareTo(bar.getLowPrice()) >= 0
                && bar.getHighPrice().compareTo(bar.getOpenPrice()) >= 0 && bar.getHighPrice().compareTo(bar.getClosePrice()) >= 0
                && bar.getLowPrice().compareTo(bar.getOpenPrice()) <= 0 && bar.getLowPrice().compareTo(bar.getClosePrice()) <= 0;
    }

    private String payloadHash(QuantMinuteBarEntity value) {
        String payload = text(value.getOpenPrice()) + '|' + text(value.getHighPrice()) + '|' + text(value.getLowPrice())
                + '|' + text(value.getClosePrice()) + '|' + value.getVolume() + '|' + text(value.getAmount()) + '|' + value.getCompletedFlag();
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte item : bytes) result.append(String.format("%02x", item & 0xff));
            return result.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(payload.hashCode());
        }
    }

    private String text(BigDecimal value) { return value == null ? "" : value.stripTrailingZeros().toPlainString(); }
}
