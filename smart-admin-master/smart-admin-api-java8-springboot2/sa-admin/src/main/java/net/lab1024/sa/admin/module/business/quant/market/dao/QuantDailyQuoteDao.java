package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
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

    @Select({"<script>",
            "SELECT q.* FROM t_quant_daily_quote q",
            "WHERE q.adjust_type = #{adjustType}",
            "AND q.security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND q.trade_date IN (",
            "  SELECT trade_date FROM (",
            "    SELECT DISTINCT trade_date FROM t_quant_daily_quote",
            "    WHERE adjust_type = #{adjustType} AND trade_date &lt;= #{scoreDate}",
            "    ORDER BY trade_date DESC LIMIT #{lookbackDays}",
            "  ) recent_dates",
            ")",
            "ORDER BY q.security_id, q.trade_date",
            "</script>"})
    List<QuantDailyQuoteEntity> selectRecentQuotesForPercentile(@Param("securityIds") List<Long> securityIds,
                                                                 @Param("scoreDate") LocalDate scoreDate,
                                                                 @Param("adjustType") String adjustType,
                                                                 @Param("lookbackDays") int lookbackDays);

    @Select({"<script>",
            "SELECT q.* FROM t_quant_daily_quote q",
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
}
