package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapCoverageVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface QuantSecurityMarketCapSnapshotDao extends BaseMapper<QuantSecurityMarketCapSnapshotEntity> {

    @Select({"<script>",
            "SELECT * FROM t_quant_security_market_cap_snapshot",
            "WHERE security_id IN <foreach collection='securityIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "AND trade_date BETWEEN #{startDate} AND #{endDate}",
            "ORDER BY security_id, trade_date",
            "</script>"})
    List<QuantSecurityMarketCapSnapshotEntity> selectRange(
            @Param("securityIds") List<Long> securityIds,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Insert({"<script>",
            "INSERT INTO t_quant_security_market_cap_snapshot",
            "(security_id, trade_date, share_effective_date, total_shares, float_shares, raw_close_price,",
            "total_market_value, float_market_value, data_source, price_basis, reliable_flag, quality_message,",
            "source_fetch_time, create_time, update_time) VALUES",
            "<foreach collection='items' item='item' separator=','>",
            "(#{item.securityId}, #{item.tradeDate}, #{item.shareEffectiveDate}, #{item.totalShares},",
            "#{item.floatShares}, #{item.rawClosePrice}, #{item.totalMarketValue}, #{item.floatMarketValue},",
            "#{item.dataSource}, #{item.priceBasis}, #{item.reliableFlag}, #{item.qualityMessage},",
            "#{item.sourceFetchTime}, #{item.createTime}, #{item.updateTime})",
            "</foreach>",
            "ON DUPLICATE KEY UPDATE share_effective_date=VALUES(share_effective_date),",
            "total_shares=VALUES(total_shares), float_shares=VALUES(float_shares),",
            "raw_close_price=VALUES(raw_close_price), total_market_value=VALUES(total_market_value),",
            "float_market_value=VALUES(float_market_value), data_source=VALUES(data_source),",
            "price_basis=VALUES(price_basis), reliable_flag=VALUES(reliable_flag),",
            "quality_message=VALUES(quality_message), source_fetch_time=VALUES(source_fetch_time),",
            "update_time=VALUES(update_time)",
            "</script>"})
    int upsertBatch(@Param("items") List<QuantSecurityMarketCapSnapshotEntity> items);

    @Select("SELECT trade_date FROM t_quant_security_market_cap_snapshot " +
            "WHERE security_id = #{securityId} AND trade_date BETWEEN #{startDate} AND #{endDate} " +
            "AND reliable_flag = 1 AND price_basis = 'RAW' " +
            "AND share_effective_date <= trade_date AND float_market_value > 0")
    List<LocalDate> selectReliableTradeDates(@Param("securityId") Long securityId,
                                              @Param("startDate") LocalDate startDate,
                                              @Param("endDate") LocalDate endDate);

    @Select("SELECT q.trade_date FROM t_quant_daily_quote q " +
            "WHERE q.security_id = #{securityId} AND q.adjust_type = 'forward' " +
            "AND q.trade_date BETWEEN #{startDate} AND #{endDate} " +
            "AND NOT EXISTS (SELECT 1 FROM t_quant_security_market_cap_snapshot cap " +
            "WHERE cap.security_id = q.security_id AND cap.trade_date = q.trade_date " +
            "AND cap.reliable_flag = 1 AND cap.price_basis = 'RAW' " +
            "AND cap.share_effective_date <= q.trade_date AND cap.float_market_value > 0) " +
            "ORDER BY q.trade_date ASC LIMIT 1")
    LocalDate selectEarliestMissingTradeDate(@Param("securityId") Long securityId,
                                              @Param("startDate") LocalDate startDate,
                                              @Param("endDate") LocalDate endDate);

    @Select("SELECT COUNT(*) FROM (SELECT 1 FROM t_quant_security_market_cap_snapshot LIMIT 1) market_cap_probe")
    int probeTable();

    @Select("SELECT COUNT(*) AS required_observation_count, " +
            "COUNT(DISTINCT q.security_id) AS required_security_count, " +
            "SUM(CASE WHEN UPPER(IFNULL(s.market, '')) <> 'BJ' " +
            "AND UPPER(IFNULL(s.symbol, '')) NOT LIKE '%.BJ' THEN 1 ELSE 0 END) " +
            "AS supported_required_observation_count, " +
            "COUNT(DISTINCT CASE WHEN UPPER(IFNULL(s.market, '')) <> 'BJ' " +
            "AND UPPER(IFNULL(s.symbol, '')) NOT LIKE '%.BJ' THEN q.security_id END) " +
            "AS supported_required_security_count " +
            "FROM t_quant_daily_quote q INNER JOIN t_quant_security s ON s.security_id = q.security_id " +
            "WHERE q.adjust_type = 'forward' AND s.security_type = 'STOCK' AND s.deleted_flag = 0 " +
            "AND q.trade_date BETWEEN #{startDate} AND #{endDate}")
    QuantMarketCapCoverageVO selectRequiredCoverage(@Param("startDate") LocalDate startDate,
                                                     @Param("endDate") LocalDate endDate);

    @Options(timeout = 180)
    @Select("SELECT COUNT(*) AS reliable_observation_count, " +
            "COUNT(DISTINCT cap.security_id) AS covered_security_count, " +
            "SUM(CASE WHEN UPPER(IFNULL(s.market, '')) <> 'BJ' " +
            "AND UPPER(IFNULL(s.symbol, '')) NOT LIKE '%.BJ' THEN 1 ELSE 0 END) " +
            "AS supported_reliable_observation_count, " +
            "COUNT(DISTINCT CASE WHEN UPPER(IFNULL(s.market, '')) <> 'BJ' " +
            "AND UPPER(IFNULL(s.symbol, '')) NOT LIKE '%.BJ' THEN cap.security_id END) " +
            "AS supported_covered_security_count, " +
            "MAX(cap.trade_date) AS latest_business_date " +
            "FROM t_quant_security s " +
            "STRAIGHT_JOIN t_quant_daily_quote q FORCE INDEX (idx_quant_daily_quote_security_adjust_date) " +
            "ON q.security_id = s.security_id " +
            "STRAIGHT_JOIN t_quant_security_market_cap_snapshot cap " +
            "FORCE INDEX (idx_quant_market_cap_security_range) " +
            "ON cap.security_id = q.security_id AND cap.trade_date = q.trade_date AND cap.reliable_flag = 1 " +
            "WHERE s.security_type = 'STOCK' AND s.deleted_flag = 0 AND q.adjust_type = 'forward' " +
            "AND q.trade_date BETWEEN #{startDate} AND #{endDate}")
    QuantMarketCapCoverageVO selectReliableCoverage(@Param("startDate") LocalDate startDate,
                                                     @Param("endDate") LocalDate endDate);

    @Select("SELECT COUNT(*) FROM t_quant_security_market_cap_snapshot " +
            "WHERE trade_date BETWEEN #{startDate} AND #{endDate} AND reliable_flag = 0")
    long countUnreliable(@Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate);
}
