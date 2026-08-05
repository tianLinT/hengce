package net.lab1024.sa.admin.module.business.quant.notification.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushNotificationSilenceEntity;
import org.apache.ibatis.annotations.Mapper;

/** 用户单日标的静默记录持久化接口。 */
@Mapper
public interface QuantPushNotificationSilenceDao extends BaseMapper<QuantPushNotificationSilenceEntity> {
}
