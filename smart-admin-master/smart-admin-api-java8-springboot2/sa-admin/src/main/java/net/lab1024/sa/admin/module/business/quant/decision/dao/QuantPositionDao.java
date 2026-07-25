package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户持仓持久化接口。 */
@Mapper
public interface QuantPositionDao extends BaseMapper<QuantPositionEntity> {
}
