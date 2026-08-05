package net.lab1024.sa.admin.module.business.quant.notification.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusRecipientBindingEntity;
import org.apache.ibatis.annotations.Mapper;

/** PushPlus多用户接收关系持久化接口。 */
@Mapper
public interface QuantPushPlusRecipientBindingDao extends BaseMapper<QuantPushPlusRecipientBindingEntity> {
}
