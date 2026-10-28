package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantTradeCalendarEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantTradeCalendarDao extends BaseMapper<QuantTradeCalendarEntity> {

    @Insert("INSERT IGNORE INTO t_quant_trade_calendar (market, trade_date, trading_day_flag, source) " +
            "SELECT DISTINCT 'CN', trade_date, 1, 'LOCAL_DAILY_QUOTE' " +
            "FROM t_quant_daily_quote WHERE adjust_type = 'forward'")
    int importFromLocalQuotes();

    @Insert("INSERT IGNORE INTO t_quant_trade_calendar (market, trade_date, trading_day_flag, source) " +
            "SELECT DISTINCT 'CN', trade_date, 1, 'LOCAL_DAILY_QUOTE' " +
            "FROM t_quant_daily_quote WHERE adjust_type = 'forward' AND trade_date > #{afterDate}")
    int importFromLocalQuotesAfter(@Param("afterDate") LocalDate afterDate);

    @Select("SELECT MAX(trade_date) FROM t_quant_daily_quote WHERE adjust_type = 'forward'")
    LocalDate selectLatestLocalQuoteDate();

    @Insert({"<script>",
            "INSERT INTO t_quant_trade_calendar (market, trade_date, trading_day_flag, source) VALUES ",
            "<foreach collection='dates' item='date' separator=','>",
            "('CN', #{date}, 1, #{source})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE trading_day_flag=VALUES(trading_day_flag), source=VALUES(source)",
            "</script>"})
    int upsertBenchmarkDates(@Param("dates") List<LocalDate> dates, @Param("source") String source);

    @Select("SELECT trade_date FROM t_quant_trade_calendar WHERE market = 'CN' AND trading_day_flag = 1 ORDER BY trade_date")
    List<LocalDate> selectTradingDates();

    @Select("SELECT trade_date FROM t_quant_trade_calendar WHERE market = 'CN' AND trading_day_flag = 1 " +
            "AND trade_date <= #{throughDate} ORDER BY trade_date DESC LIMIT #{count}")
    List<LocalDate> selectRecentTradingDatesThroughDate(@Param("throughDate") LocalDate throughDate,
                                                         @Param("count") int count);

    @Select("SELECT MAX(trade_date) FROM t_quant_trade_calendar WHERE market = 'CN' AND trading_day_flag = 1")
    LocalDate selectLatestTradingDate();

    @Select("SELECT COUNT(*) FROM t_quant_trade_calendar WHERE market = 'CN' AND trading_day_flag = 1 " +
            "AND trade_date > #{afterDate} AND trade_date <= #{throughDate}")
    Integer countTradingDatesAfter(@Param("afterDate") LocalDate afterDate,
                                   @Param("throughDate") LocalDate throughDate);
}
