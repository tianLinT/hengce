package net.lab1024.sa.admin.module.business.quant.watchlist.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistGroupEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户自选分组持久化接口。 */
@Mapper
public interface QuantWatchlistGroupDao extends BaseMapper<QuantWatchlistGroupEntity> {
}
