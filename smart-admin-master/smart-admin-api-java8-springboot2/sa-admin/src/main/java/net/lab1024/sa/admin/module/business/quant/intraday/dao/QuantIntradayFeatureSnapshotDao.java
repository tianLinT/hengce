package net.lab1024.sa.admin.module.business.quant.intraday.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayFeatureSnapshotEntity;
import org.apache.ibatis.annotations.Mapper;

/** 盘中特征快照持久化接口。 */
@Mapper
public interface QuantIntradayFeatureSnapshotDao extends BaseMapper<QuantIntradayFeatureSnapshotEntity> {
}

