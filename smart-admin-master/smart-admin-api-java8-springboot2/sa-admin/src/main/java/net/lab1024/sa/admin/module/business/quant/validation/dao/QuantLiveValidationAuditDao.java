package net.lab1024.sa.admin.module.business.quant.validation.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.validation.domain.entity.QuantLiveValidationAuditEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface QuantLiveValidationAuditDao extends BaseMapper<QuantLiveValidationAuditEntity> {
}
