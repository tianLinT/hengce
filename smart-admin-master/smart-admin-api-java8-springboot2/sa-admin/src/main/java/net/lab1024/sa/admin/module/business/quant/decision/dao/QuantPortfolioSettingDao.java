package net.lab1024.sa.admin.module.business.quant.decision.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioSettingEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户资金规模与风险偏好配置持久化接口。 */
@Mapper
public interface QuantPortfolioSettingDao extends BaseMapper<QuantPortfolioSettingEntity> {
}
