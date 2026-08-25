package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import org.apache.ibatis.annotations.Mapper;

/** 因子分层收益验证批次记录持久化接口。 */
@Mapper
public interface QuantFactorLayerValidationRunDao extends BaseMapper<QuantFactorLayerValidationRunEntity> {
}