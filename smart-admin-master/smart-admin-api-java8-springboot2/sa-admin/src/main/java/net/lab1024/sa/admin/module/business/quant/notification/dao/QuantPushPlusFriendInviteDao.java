package net.lab1024.sa.admin.module.business.quant.notification.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusFriendInviteEntity;
import org.apache.ibatis.annotations.Mapper;

/** PushPlus一次性好友邀请持久化接口。 */
@Mapper
public interface QuantPushPlusFriendInviteDao extends BaseMapper<QuantPushPlusFriendInviteEntity> {
}
