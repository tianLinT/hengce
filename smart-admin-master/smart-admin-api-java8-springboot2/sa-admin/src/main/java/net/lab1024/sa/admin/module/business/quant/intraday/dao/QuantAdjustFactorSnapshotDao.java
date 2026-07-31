package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantAdjustFactorSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** 时点复权换算快照持久化。 */
@Mapper
public interface QuantAdjustFactorSnapshotDao extends BaseMapper<QuantAdjustFactorSnapshotEntity> {

    @Insert("INSERT INTO t_quant_adjust_factor_snapshot " +
            "(security_id,trade_date,price_basis,official_prev_close,reference_adjusted_close,conversion_factor,available_time,data_source,create_time) " +
            "VALUES (#{securityId},#{tradeDate},#{priceBasis},#{officialPrevClose},#{referenceAdjustedClose},#{conversionFactor},#{availableTime},#{dataSource},NOW()) " +
            "ON DUPLICATE KEY UPDATE official_prev_close=VALUES(official_prev_close),reference_adjusted_close=VALUES(reference_adjusted_close)," +
            "conversion_factor=VALUES(conversion_factor),available_time=VALUES(available_time),data_source=VALUES(data_source)")
    int upsert(QuantAdjustFactorSnapshotEntity entity);
}
