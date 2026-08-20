package net.lab1024.sa.admin.module.business.quant.notification.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationPreferenceEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户级PushPlus提醒类型偏好持久化接口。 */
@Mapper
public interface QuantPushNotificationPreferenceDao extends BaseMapper<QuantPushNotificationPreferenceEntity> {
}