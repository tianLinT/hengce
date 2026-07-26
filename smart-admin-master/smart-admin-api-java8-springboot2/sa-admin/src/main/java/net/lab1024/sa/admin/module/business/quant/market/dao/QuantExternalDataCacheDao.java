package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface QuantExternalDataCacheDao extends BaseMapper<QuantExternalDataCacheEntity> {

    @Insert("INSERT INTO t_quant_external_data_cache " +
            "(provider, data_type, security_id, symbol, payload_json, fetched_at, expires_at, last_error, update_time) " +
            "VALUES (#{item.provider}, #{item.dataType}, #{item.securityId}, #{item.symbol}, #{item.payloadJson}, " +
            "#{item.fetchedAt}, #{item.expiresAt}, NULL, #{item.updateTime}) " +
            "ON DUPLICATE KEY UPDATE security_id=VALUES(security_id), payload_json=VALUES(payload_json), " +
            "fetched_at=VALUES(fetched_at), expires_at=VALUES(expires_at), last_error=NULL, update_time=VALUES(update_time)")
    int upsert(@Param("item") QuantExternalDataCacheEntity item);

    @Update("UPDATE t_quant_external_data_cache SET last_error=#{error}, update_time=NOW() " +
            "WHERE provider=#{provider} AND data_type=#{dataType} AND symbol=#{symbol}")
    int markError(@Param("provider") String provider, @Param("dataType") String dataType,
                  @Param("symbol") String symbol, @Param("error") String error);
}
