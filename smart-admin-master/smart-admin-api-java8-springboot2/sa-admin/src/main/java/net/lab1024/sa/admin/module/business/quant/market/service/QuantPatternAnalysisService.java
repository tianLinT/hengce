package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternAnalysisForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 查询本地历史K线并执行可复核的形态研判。 */
@Service
public class QuantPatternAnalysisService {

    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;

    @Resource
    private QuantPatternStrategyConfig patternStrategyConfig;

    private final QuantPatternAnalysisEngine analysisEngine = new QuantPatternAnalysisEngine();

    /** 按请求周期聚合行情并返回形态、关键价位和条件化情景。 */
    public ResponseDTO<QuantPatternAnalysisVO> analyze(QuantPatternAnalysisForm form) {
        int count = Math.max(120, Math.min(1500, form.getCount() == null ? 600 : form.getCount()));
        List<QuantDailyQuoteEntity> source = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, form.getAdjustType())
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT " + count));
        Collections.reverse(source);
        List<QuantDailyQuoteEntity> periodBars = aggregate(source, form.getPeriod());
        return ResponseDTO.ok(analysisEngine.analyze(periodBars, form.getPeriod(), patternStrategyConfig));
    }

    /** 将日K聚合为周K或月K；日线请求保持原始顺序。 */
    static List<QuantDailyQuoteEntity> aggregate(List<QuantDailyQuoteEntity> source, String period) {
        if (source == null || source.isEmpty()) return new ArrayList<>();
        if ("day".equals(period)) return new ArrayList<>(source);
        Map<String, List<QuantDailyQuoteEntity>> groups = new LinkedHashMap<>();
        for (QuantDailyQuoteEntity bar : source) {
            if (bar == null || bar.getTradeDate() == null) continue;
            String key = periodKey(bar.getTradeDate(), period);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(bar);
        }
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (List<QuantDailyQuoteEntity> group : groups.values()) {
            if (!group.isEmpty()) result.add(aggregateGroup(group));
        }
        return result;
    }

    private static String periodKey(LocalDate date, String period) {
        if ("week".equals(period)) {
            return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
        }
        return YearMonth.from(date).toString();
    }

    private static QuantDailyQuoteEntity aggregateGroup(List<QuantDailyQuoteEntity> group) {
        QuantDailyQuoteEntity first = group.get(0);
        QuantDailyQuoteEntity last = group.get(group.size() - 1);
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setSecurityId(last.getSecurityId());
        result.setAdjustType(last.getAdjustType());
        result.setTradeDate(last.getTradeDate());
        result.setOpenPrice(first.getOpenPrice());
        result.setClosePrice(last.getClosePrice());
        result.setPrevClose(first.getPrevClose());
        BigDecimal high = null;
        BigDecimal low = null;
        BigDecimal amount = BigDecimal.ZERO;
        long volume = 0L;
        for (QuantDailyQuoteEntity bar : group) {
            if (bar.getHighPrice() != null && (high == null || bar.getHighPrice().compareTo(high) > 0)) high = bar.getHighPrice();
            if (bar.getLowPrice() != null && (low == null || bar.getLowPrice().compareTo(low) < 0)) low = bar.getLowPrice();
            if (bar.getAmount() != null) amount = amount.add(bar.getAmount());
            if (bar.getVolume() != null && bar.getVolume() > 0L) {
                volume = Long.MAX_VALUE - volume < bar.getVolume() ? Long.MAX_VALUE : volume + bar.getVolume();
            }
        }
        result.setHighPrice(high);
        result.setLowPrice(low);
        result.setAmount(amount);
        result.setVolume(volume);
        return result;
    }
}
