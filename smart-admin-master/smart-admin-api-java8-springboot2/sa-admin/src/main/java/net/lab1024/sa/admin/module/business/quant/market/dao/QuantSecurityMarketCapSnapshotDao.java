package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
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
}
