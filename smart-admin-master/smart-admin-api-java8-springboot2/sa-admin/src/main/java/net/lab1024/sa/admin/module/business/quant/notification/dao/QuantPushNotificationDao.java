package net.lab1024.sa.admin.module.business.quant.notification.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationEntity;
import org.apache.ibatis.annotations.Mapper;

/** 持仓信号推送记录持久化接口。 */
@Mapper
public interface QuantPushNotificationDao extends BaseMapper<QuantPushNotificationEntity> {
}
