package net.lab1024.sa.admin.module.business.quant.decision.dao;

import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * 候选池行情读取接口。
 *
 * <p>按交易日历一次读取最近若干个交易日的有效A股/ETF前复权日K，兼容MySQL 5.7和8.0。</p>
 */
@Mapper
public interface QuantCandidateDao {

    /** 查询通过数据质量检查且满足标的类型条件的证券ID。 */
    @Select({
            "SELECT s.security_id",
            "FROM t_quant_security s",
            "JOIN t_quant_data_quality dq ON dq.security_id = s.security_id AND dq.adjust_type = 'forward'",
            "  AND (",
            "    (dq.quality_status = 'COMPLETE' AND dq.latest_date >= #{cutoffDate})",
            "    OR (dq.quality_status = 'MISSING_LATEST' AND dq.expected_latest_date > #{cutoffDate}",
            "        AND dq.latest_date >= #{cutoffDate} AND dq.missing_count = 1)",
            "  )",
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1",
            "  AND s.security_type IN ('STOCK', 'ETF')",
            "  AND (#{securityType} = 'ALL' OR s.security_type = #{securityType})",
            "ORDER BY s.security_id"
    })
    List<Long> selectCandidateSecurityIds(@Param("securityType") String securityType,
                                          @Param("cutoffDate") LocalDate cutoffDate);

    /** 取得最近若干交易日中最早的日期，后续批量日K查询使用日期范围索引。 */
    @Select({
            "SELECT MIN(recent.trade_date) FROM (",
            "  SELECT trade_date FROM t_quant_trade_calendar",
            "  WHERE market = 'CN' AND trading_day_flag = 1 AND trade_date <= #{cutoffDate}",
            "  ORDER BY trade_date DESC LIMIT #{historyCount}",
            ") recent"
    })
    LocalDate selectCandidateHistoryStartDate(@Param("historyCount") int historyCount,
                                               @Param("cutoffDate") LocalDate cutoffDate);

    /**
     * 分批查询指定标的的近期前复权日K。
     *
     * <p>每批标的数量由业务层限制，避免一次传输全市场约四十万行数据导致连接中断。</p>
     */
    @Select({
            "<script>",
            "SELECT s.security_id, s.symbol, s.security_name, s.security_type, s.market, s.industry_name, s.listing_date,",
            "       q.trade_date, q.open_price, q.high_price, q.low_price, q.close_price,",
            "       q.prev_close, q.volume, q.amount",
            "FROM t_quant_daily_quote q FORCE INDEX (uk_quant_daily_quote)",
            "JOIN t_quant_security s ON s.security_id = q.security_id",
            "WHERE q.adjust_type = 'forward' AND q.trade_date BETWEEN #{startDate} AND #{cutoffDate}",
            "  AND q.security_id IN",
            "  <foreach collection='securityIds' item='securityId' open='(' separator=',' close=')'>",
            "    #{securityId}",
            "  </foreach>",
            "ORDER BY q.security_id, q.trade_date",
            "</script>"
    })
    List<CandidateQuoteRowDTO> selectRecentCandidateQuotesBySecurityIds(
            @Param("securityIds") List<Long> securityIds,
            @Param("startDate") LocalDate startDate,
            @Param("cutoffDate") LocalDate cutoffDate);

    @Select("SELECT COUNT(*) FROM t_quant_security s LEFT JOIN t_quant_data_quality q " +
            "ON q.security_id = s.security_id AND q.adjust_type = 'forward' " +
            "WHERE s.deleted_flag = 0 AND s.listed_flag = 1 AND s.security_type IN ('STOCK','ETF') " +
            "AND (#{securityType} = 'ALL' OR s.security_type = #{securityType}) " +
            "AND (q.quality_id IS NULL OR NOT COALESCE((" +
            "  (q.quality_status = 'COMPLETE' AND q.latest_date >= #{cutoffDate}) OR " +
            "  (q.quality_status = 'MISSING_LATEST' AND q.expected_latest_date > #{cutoffDate} " +
            "   AND q.latest_date >= #{cutoffDate} AND q.missing_count = 1)" +
            "), FALSE))")
    int countQualityExcludedSecurities(@Param("securityType") String securityType,
                                       @Param("cutoffDate") LocalDate cutoffDate);
}

