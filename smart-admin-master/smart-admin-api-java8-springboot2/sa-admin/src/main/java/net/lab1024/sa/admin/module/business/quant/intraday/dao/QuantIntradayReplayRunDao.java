package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import org.apache.ibatis.annotations.Mapper;

/** 盘中分钟回放运行记录持久化接口。 */
@Mapper
public interface QuantIntradayReplayRunDao extends BaseMapper<QuantIntradayReplayRunEntity> {
}
