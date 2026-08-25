package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradaySignalAdoptionEntity;
import org.apache.ibatis.annotations.Mapper;

/** 盘中信号人工采纳记录持久化接口。 */
@Mapper
public interface QuantIntradaySignalAdoptionDao extends BaseMapper<QuantIntradaySignalAdoptionEntity> {
}
