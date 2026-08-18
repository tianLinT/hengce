package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncDetailEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuantKlineSyncDetailDao extends BaseMapper<QuantKlineSyncDetailEntity> {

    @Select("SELECT security_id FROM t_quant_kline_sync_detail " +
            "WHERE security_id IS NOT NULL AND sync_result IN ('FAILED', 'RUNNING') " +
            "ORDER BY detail_id DESC LIMIT #{limit}")
    List<Long> selectRecentFailedOrRunningSecurityIds(@Param("limit") int limit);
}