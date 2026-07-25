package net.lab1024.sa.admin.module.business.quant.watchlist.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity.QuantWatchlistItemEntity;
import org.apache.ibatis.annotations.Mapper;

/** 自选分组证券条目持久化接口。 */
@Mapper
public interface QuantWatchlistItemDao extends BaseMapper<QuantWatchlistItemEntity> {
}
