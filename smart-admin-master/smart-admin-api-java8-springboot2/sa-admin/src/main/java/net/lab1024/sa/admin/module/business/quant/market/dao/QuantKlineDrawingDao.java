package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineDrawingEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户K线画线快照持久化接口。 */
@Mapper
public interface QuantKlineDrawingDao extends BaseMapper<QuantKlineDrawingEntity> {
}