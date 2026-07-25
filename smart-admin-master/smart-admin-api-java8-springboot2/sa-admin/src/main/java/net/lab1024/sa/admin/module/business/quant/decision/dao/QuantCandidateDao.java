package net.lab1024.sa.admin.module.business.quant.decision.dao;

import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 候选池行情读取接口。
 *
 * <p>使用MySQL 8窗口函数一次读取每只有效A股/ETF最近若干根前复权日K，避免逐只查询。</p>
 */
@Mapper
public interface QuantCandidateDao {

    /** 查询所有有效标的最近的前复权日K，结果按标的和交易日升序排列。 */
    @Select({
            "SELECT s.security_id, s.symbol, s.security_name, s.security_type, s.market,",
            "       q.trade_date, q.open_price, q.high_price, q.low_price, q.close_price,",
            "       q.prev_close, q.volume, q.amount",
            "FROM t_quant_security s",
            "JOIN (",
            "  SELECT ranked.* FROM (",
            "    SELECT dq.security_id, dq.trade_date, dq.open_price, dq.high_price, dq.low_price,",
            "           dq.close_price, dq.prev_close, dq.volume, dq.amount,",
            "           ROW_NUMBER() OVER (PARTITION BY dq.security_id ORDER BY dq.trade_date DESC) AS rn",
            "    FROM t_quant_daily_quote dq",
            "    WHERE dq.adjust_type = 'forward'",
            "      AND dq.trade_date >= DATE_SUB((SELECT MAX(mx.trade_date) FROM t_quant_daily_quote mx WHERE mx.adjust_type = 'forward'), INTERVAL 180 DAY)",
            "  ) ranked WHERE ranked.rn <= #{historyCount}",
            ") q ON q.security_id = s.security_id",
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1",
            "  AND s.security_type IN ('STOCK', 'ETF')",
            "ORDER BY s.security_id, q.trade_date"
    })
    List<CandidateQuoteRowDTO> selectRecentCandidateQuotes(@Param("historyCount") int historyCount);
}
