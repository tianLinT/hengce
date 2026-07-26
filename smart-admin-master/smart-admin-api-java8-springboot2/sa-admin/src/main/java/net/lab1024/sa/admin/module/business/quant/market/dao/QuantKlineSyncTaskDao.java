package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuantKlineSyncTaskDao extends BaseMapper<QuantKlineSyncTaskEntity> {
}
