package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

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
}
