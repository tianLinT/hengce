package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;
import org.apache.ibatis.annotations.Mapper;

/** 分钟回放逐次决策持久化接口。 */
@Mapper
public interface QuantIntradayReplayDecisionDao extends BaseMapper<QuantIntradayReplayDecisionEntity> {
}
