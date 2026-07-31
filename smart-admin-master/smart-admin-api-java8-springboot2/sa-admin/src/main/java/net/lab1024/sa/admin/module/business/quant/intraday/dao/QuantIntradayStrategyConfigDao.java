package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import org.apache.ibatis.annotations.Mapper;

/** 盘中策略配置版本持久化接口。 */
@Mapper
public interface QuantIntradayStrategyConfigDao extends BaseMapper<QuantIntradayStrategyConfigEntity> {
}

