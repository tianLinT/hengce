package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorRecommendationRunEntity;
import org.apache.ibatis.annotations.Mapper;

/** 因子参数推荐运行记录持久化接口。 */
@Mapper
public interface QuantFactorRecommendationRunDao extends BaseMapper<QuantFactorRecommendationRunEntity> {
}
