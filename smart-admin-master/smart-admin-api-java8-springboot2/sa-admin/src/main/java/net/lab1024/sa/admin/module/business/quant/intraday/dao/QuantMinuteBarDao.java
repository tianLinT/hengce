package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantMinuteBarEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** 标准化分钟K持久化接口。 */
@Mapper
public interface QuantMinuteBarDao extends BaseMapper<QuantMinuteBarEntity> {

    @Insert("INSERT INTO t_quant_minute_bar " +
            "(security_id,trade_date,bar_time,bar_start,bar_end,event_time,available_time,ingested_at,completed_at,period," +
            "open_price,high_price,low_price,close_price,volume,amount,turnover_rate,float_shares_snapshot,price_basis," +
            "official_prev_close,adjust_factor_snapshot_id,payload_hash,data_source,fetched_at,completed_flag,quality_status,create_time,update_time) " +
            "VALUES (#{securityId},#{tradeDate},#{barTime},#{barStart},#{barEnd},#{eventTime},#{availableTime},#{ingestedAt},#{completedAt},#{period}," +
            "#{openPrice},#{highPrice},#{lowPrice},#{closePrice},#{volume},#{amount},#{turnoverRate},#{floatSharesSnapshot},#{priceBasis}," +
            "#{officialPrevClose},#{adjustFactorSnapshotId},#{payloadHash},#{dataSource},#{fetchedAt},#{completedFlag},#{qualityStatus},NOW(),NOW()) " +
            "ON DUPLICATE KEY UPDATE bar_start=VALUES(bar_start),bar_end=VALUES(bar_end),event_time=VALUES(event_time)," +
            "available_time=VALUES(available_time),ingested_at=VALUES(ingested_at),completed_at=VALUES(completed_at)," +
            "open_price=VALUES(open_price),high_price=VALUES(high_price),low_price=VALUES(low_price),close_price=VALUES(close_price)," +
            "volume=VALUES(volume),amount=VALUES(amount),turnover_rate=VALUES(turnover_rate),float_shares_snapshot=VALUES(float_shares_snapshot)," +
            "price_basis=VALUES(price_basis),official_prev_close=VALUES(official_prev_close),adjust_factor_snapshot_id=VALUES(adjust_factor_snapshot_id)," +
            "update_time=IF(payload_hash <=> VALUES(payload_hash),update_time,NOW()),payload_hash=VALUES(payload_hash)," +
            "data_source=VALUES(data_source),fetched_at=VALUES(fetched_at),completed_flag=VALUES(completed_flag),quality_status=VALUES(quality_status)")
    int upsert(QuantMinuteBarEntity entity);
}
