package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantDailyQuoteSummaryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantForwardBenchmarkDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/** 证券日K行情持久化接口。 */
@Mapper
public interface QuantDailyQuoteDao extends BaseMapper<QuantDailyQuoteEntity> {

    @Insert({"<script>",
            "INSERT INTO t_quant_daily_quote (security_id, trade_date, adjust_type, open_price, high_price, low_price, close_price, prev_close, volume, amount, source_timestamp) VALUES ",
            "<foreach collection='list' item='item' separator=','>",
            "(#{item.securityId}, #{item.tradeDate}, #{item.adjustType}, #{item.openPrice}, #{item.highPrice}, #{item.lowPrice}, #{item.closePrice}, #{item.prevClose}, #{item.volume}, #{item.amount}, #{item.sourceTimestamp})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE open_price=VALUES(open_price), high_price=VALUES(high_price), low_price=VALUES(low_price), ",
            "close_price=VALUES(close_price), prev_close=VALUES(prev_close), volume=VALUES(volume), amount=VALUES(amount), source_timestamp=VALUES(source_timestamp)",
            "</script>"})
    int upsertBatch(@Param("list") List<QuantDailyQuoteEntity> list);

    @Select({"<script>",
            "SELECT q.trade_date, q.open_price, q.high_price, q.low_price, q.close_price, q.prev_close, q.volume, q.amount",
            "FROM t_quant_daily_quote q",
            "WHERE q.security_id = #{securityId}",
            "AND q.adjust_type = #{adjustType}",
            "ORDER BY q.trade_date DESC",
            "LIMIT #{count}",
            "</script>"})
    List<QuantDailyQuoteEntity> selectRecentKlines(@Param("securityId") Long securityId,
                                                    @Param("adjustType") String adjustType,
                                                    @Param("count") int count);

    /** 收盘信号必须固定到已确认行情日，禁止读取该日之后的数据。 */
    @Select("SELECT * FROM t_quant_daily_quote WHERE security_id = #{securityId} " +
            "AND adjust_type = #{adjustType} AND trade_date <= #{tradeDate} " +
            "ORDER BY trade_date DESC, daily_quote_id DESC LIMIT #{count}")
    List<QuantDailyQuoteEntity> selectRecentKlinesThroughDate(@Param("securityId") Long securityId,
                                                               @Param("adjustType") String adjustType,
                                                               @Param("tradeDate") LocalDate tradeDate,
                                                               @Param("count") int count);

    /**
     * 批量读取实时行情计算均线所需的历史K线。
     *
     * <p>实时行情原先按标的逐只查询最近59根K线，候选池较大时会产生明显的
     * N+1 数据库往返。这里按一批标的和日期范围一次读取，服务层再按标的分组，
     * 保持原有均线口径不变。</p>
     */
    @Select({"<script>",
            "SELECT q.security_id, q.trade_date, q.close_price",
            "FROM t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date)",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND q.trade_date &gt;= #{startDate}",
            "AND q.trade_date &lt;= #{endDate}",
            "ORDER BY q.security_id, q.trade_date DESC",
            "</script>"})
    List<QuantDailyQuoteEntity> selectRealtimeHistoryBatch(@Param("securityIds") List<Long> securityIds,
                                                             @Param("adjustType") String adjustType,
                                                             @Param("startDate") LocalDate startDate,
                                                             @Param("endDate") LocalDate endDate);

    /** 全量质量巡检按小批标的一次读取，避免逐只往返数据库。 */
    @Select({"<script>",
            "SELECT q.* FROM t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date)",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "ORDER BY q.security_id, q.trade_date",
            "</script>"})
    List<QuantDailyQuoteEntity> selectQualityCheckQuotes(@Param("securityIds") List<Long> securityIds,
                                                          @Param("adjustType") String adjustType);

    /** 标的中心列表按当前页批量读取真实日K落库情况，避免质量巡检表未刷新导致“最新日K”显示滞后。 */
    @Select({"<script>",
            "SELECT q.security_id AS securityId, COUNT(*) AS actualCount,",
            "MIN(q.trade_date) AS earliestDate, MAX(q.trade_date) AS latestDate",
            "FROM t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date)",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "GROUP BY q.security_id",
            "</script>"})
    List<QuantDailyQuoteSummaryDTO> selectQuoteSummariesBySecurityIds(@Param("securityIds") List<Long> securityIds,
                                                                       @Param("adjustType") String adjustType);

    @Select({"<script>",
            "SELECT q.* FROM t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date)",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND q.trade_date &gt;= (",
            "  SELECT MIN(recent_dates.trade_date) FROM (",
            "    SELECT trade_date FROM t_quant_trade_calendar",
            "    WHERE market = 'CN' AND trading_day_flag = 1 AND trade_date &lt;= #{scoreDate}",
            "    ORDER BY trade_date DESC LIMIT #{lookbackDays}",
            "  ) recent_dates",
            ")",
            "AND q.trade_date &lt;= #{scoreDate}",
            "ORDER BY q.security_id, q.trade_date",
            "</script>"})
    List<QuantDailyQuoteEntity> selectRecentQuotesForPercentile(@Param("securityIds") List<Long> securityIds,
                                                                 @Param("scoreDate") LocalDate scoreDate,
                                                                 @Param("adjustType") String adjustType,
                                                                 @Param("lookbackDays") int lookbackDays);

    @Select({"<script>",
            "SELECT q.* FROM t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date)",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND q.trade_date &gt;= #{startDate}",
            "AND q.trade_date &lt;= #{endDate}",
            "ORDER BY q.security_id, q.trade_date",
            "</script>"})
    List<QuantDailyQuoteEntity> selectBySecurityIdsAndDateRange(@Param("securityIds") List<Long> securityIds,
                                                                 @Param("startDate") LocalDate startDate,
                                                                 @Param("endDate") LocalDate endDate,
                                                                 @Param("adjustType") String adjustType);

    @Select({"<script>",
            "SELECT COUNT(*) AS sample_count,",
            "AVG((end_q.close_price / start_q.close_price - 1) * 100) AS return_pct",
            "FROM t_quant_daily_quote start_q",
            "JOIN t_quant_security s ON s.security_id = start_q.security_id AND s.security_type = 'STOCK'",
            "JOIN t_quant_daily_quote end_q ON end_q.daily_quote_id = (",
            " SELECT q2.daily_quote_id FROM t_quant_daily_quote q2",
            " WHERE q2.security_id = start_q.security_id AND q2.adjust_type = 'forward'",
            " AND q2.trade_date BETWEEN #{startDate} AND #{endDate}",
            " ORDER BY q2.trade_date DESC, q2.daily_quote_id DESC LIMIT 1)",
            "WHERE start_q.adjust_type = 'forward' AND start_q.trade_date = #{startDate}",
            "AND start_q.close_price IS NOT NULL AND start_q.close_price &gt; 0",
            "AND end_q.close_price IS NOT NULL",
            "<if test='industryName != null and industryName != &quot;&quot;'>",
            "AND EXISTS (SELECT 1 FROM t_quant_security_industry_history h",
            " WHERE h.security_id = start_q.security_id AND h.reliable_flag = 1",
            " AND h.industry_name = #{industryName} AND h.effective_start_date &lt;= #{startDate}",
            " AND (h.effective_end_date IS NULL OR h.effective_end_date &gt;= #{startDate}))",
            "</if>",
            "</script>"})
    QuantForwardBenchmarkDTO selectForwardBenchmark(@Param("startDate") LocalDate startDate,
                                                      @Param("endDate") LocalDate endDate,
                                                      @Param("industryName") String industryName);

    @Select("SELECT COUNT(DISTINCT q.security_id) FROM t_quant_daily_quote q " +
            "JOIN t_quant_security s ON s.security_id = q.security_id " +
            "WHERE q.adjust_type = 'forward' AND q.trade_date = #{tradeDate} " +
            "AND s.deleted_flag = 0 AND s.listed_flag = 1 " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType})")
    int countQuotesOnDate(@Param("tradeDate") LocalDate tradeDate,
                          @Param("securityType") String securityType);
}
