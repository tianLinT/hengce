package net.lab1024.sa.admin.module.business.quant.signal.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.signal.domain.entity.QuantSignalEntity;
import org.apache.ibatis.annotations.Mapper;

/** 策略研究信号持久化接口。 */
@Mapper
public interface QuantSignalDao extends BaseMapper<QuantSignalEntity> {
}
