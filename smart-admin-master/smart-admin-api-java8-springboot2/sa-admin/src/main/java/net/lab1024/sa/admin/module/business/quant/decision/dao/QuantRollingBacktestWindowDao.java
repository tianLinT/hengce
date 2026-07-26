package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestWindowEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuantRollingBacktestWindowDao extends BaseMapper<QuantRollingBacktestWindowEntity> {
}
