package net.lab1024.sa.admin.module.business.quant.strategy.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户自定义策略持久化接口。 */
@Mapper
public interface QuantStrategyDao extends BaseMapper<QuantStrategyEntity> {
}
