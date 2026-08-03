package net.lab1024.sa.admin.module.system.weixin.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.system.weixin.domain.entity.EmployeeWeixinBindingEntity;
import org.apache.ibatis.annotations.Mapper;

/** 员工微信绑定数据访问。 */
@Mapper
public interface EmployeeWeixinBindingDao extends BaseMapper<EmployeeWeixinBindingEntity> {
}

