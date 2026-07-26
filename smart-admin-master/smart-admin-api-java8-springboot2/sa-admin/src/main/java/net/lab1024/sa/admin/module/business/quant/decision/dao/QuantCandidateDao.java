package net.lab1024.sa.admin.module.business.quant.decision.dao;

import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 候选池行情读取接口。
 *
 * <p>按交易日历一次读取最近若干个交易日的有效A股/ETF前复权日K，兼容MySQL 5.7和8.0。</p>
 */
@Mapper
public interface QuantCandidateDao {

    /** 查询所有有效标的最近的前复权日K，结果按标的和交易日升序排列。 */
    @Select({
            "SELECT s.security_id, s.symbol, s.security_name, s.security_type, s.market,",
            "       q.trade_date, q.open_price, q.high_price, q.low_price, q.close_price,",
            "       q.prev_close, q.volume, q.amount",
            "FROM (",
            "  SELECT trade_date FROM t_quant_trade_calendar",
            "  WHERE market = 'CN' AND trading_day_flag = 1",
            "  ORDER BY trade_date DESC LIMIT #{historyCount}",
            ") recent_date",
            "JOIN t_quant_daily_quote q ON q.trade_date = recent_date.trade_date AND q.adjust_type = 'forward'",
            "JOIN t_quant_security s ON s.security_id = q.security_id",
            "JOIN t_quant_data_quality dq ON dq.security_id = s.security_id AND dq.adjust_type = 'forward' AND dq.quality_status = 'COMPLETE'",
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1",
            "  AND s.security_type IN ('STOCK', 'ETF')",
            "ORDER BY s.security_id, q.trade_date"
    })
    List<CandidateQuoteRowDTO> selectRecentCandidateQuotes(@Param("historyCount") int historyCount);

    @Select("SELECT COUNT(*) FROM t_quant_security s LEFT JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF') " +
            "AND (q.quality_id IS NULL OR q.quality_status <> 'COMPLETE')")
    int countQualityExcludedSecurities();
}
