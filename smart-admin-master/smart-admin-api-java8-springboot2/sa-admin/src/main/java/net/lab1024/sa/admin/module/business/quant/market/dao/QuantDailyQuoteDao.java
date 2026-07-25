package net.lab1024.sa.admin.module.business.quant.market.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.apache.ibatis.annotations.Mapper;

/** 证券日K行情持久化接口。 */
@Mapper
public interface QuantDailyQuoteDao extends BaseMapper<QuantDailyQuoteEntity> {
}
