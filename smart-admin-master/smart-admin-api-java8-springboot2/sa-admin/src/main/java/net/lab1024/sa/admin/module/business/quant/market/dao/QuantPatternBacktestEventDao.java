package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestEventEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuantPatternBacktestEventDao extends BaseMapper<QuantPatternBacktestEventEntity> {
}