package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.ibatis.annotations.Mapper;

/** 证券标的主数据持久化接口。 */
@Mapper
public interface QuantSecurityDao extends BaseMapper<QuantSecurityEntity> {
}
