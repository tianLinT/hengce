package net.lab1024.sa.admin.module.system.registration.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.system.registration.domain.entity.UserRegistrationAuditEntity;
import org.apache.ibatis.annotations.Mapper;

/** 注册审核轨迹数据访问。 */
@Mapper
public interface UserRegistrationAuditDao extends BaseMapper<UserRegistrationAuditEntity> {
}

