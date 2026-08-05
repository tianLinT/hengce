package net.lab1024.sa.admin.module.system.registration.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.system.registration.domain.entity.UserRegistrationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 注册申请数据访问。 */
@Mapper
public interface UserRegistrationDao extends BaseMapper<UserRegistrationEntity> {
    @Select("SELECT * FROM t_user_registration WHERE registration_id = #{registrationId} FOR UPDATE")
    UserRegistrationEntity selectForUpdate(Long registrationId);
}

