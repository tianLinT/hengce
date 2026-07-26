package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuantRollingBacktestRunDao extends BaseMapper<QuantRollingBacktestRunEntity> {
}
