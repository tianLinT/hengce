package net.lab1024.sa.admin.module.business.quant.strategy.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyBindingEntity;
import org.apache.ibatis.annotations.Mapper;

/** 策略应用范围绑定持久化接口。 */
@Mapper
public interface QuantStrategyBindingDao extends BaseMapper<QuantStrategyBindingEntity> {
}
