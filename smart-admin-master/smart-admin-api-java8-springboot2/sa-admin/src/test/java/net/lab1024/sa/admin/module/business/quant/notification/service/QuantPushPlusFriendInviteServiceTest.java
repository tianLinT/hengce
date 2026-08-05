package net.lab1024.sa.admin.module.business.quant.notification.service;

import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import net.lab1024.sa.admin.module.business.quant.notification.dao.QuantPushPlusFriendInviteDao;
import net.lab1024.sa.admin.module.business.quant.notification.domain.entity.QuantPushPlusFriendInviteEntity;
import net.lab1024.sa.admin.module.business.quant.notification.domain.form.QuantPushPlusFriendCallbackForm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class QuantPushPlusFriendInviteServiceTest {
    private QuantPushPlusFriendInviteDao inviteDao;
    private QuantPushPlusRecipientBindingService bindingService;
    private QuantPushPlusFriendInviteService service;

    @BeforeEach
    void setUp() {
        inviteDao = mock(QuantPushPlusFriendInviteDao.class); bindingService = mock(QuantPushPlusRecipientBindingService.class);
        service = new QuantPushPlusFriendInviteService(); ReflectionTestUtils.setField(service, "inviteDao", inviteDao);
        ReflectionTestUtils.setField(service, "bindingService", bindingService);
        ReflectionTestUtils.setField(service, "config", new PushPlusNotificationConfig());
    }

    @Test
    void callbackShouldBindExactlyOnceAndRedactTokenFromAuditPayload() {
        QuantPushPlusFriendInviteEntity invite = pendingInvite(); when(inviteDao.selectOne(any())).thenReturn(invite);
        when(bindingService.bindFromInvite(8L, "friend-secret-token", "测试用户")).thenReturn(12L);
        QuantPushPlusFriendInviteService.CallbackResult result = service.bindCallback(callback());
        assertTrue(result.isHandled()); assertTrue(result.isShouldTest());
        ArgumentCaptor<QuantPushPlusFriendInviteEntity> captor = ArgumentCaptor.forClass(QuantPushPlusFriendInviteEntity.class);
        verify(inviteDao).updateById(captor.capture());
        assertFalse(captor.getValue().getCallbackPayload().contains("friend-secret-token"));
        assertTrue("BOUND".equals(captor.getValue().getInviteStatus()));
    }

    @Test
    void repeatedBoundCallbackShouldBeIdempotent() {
        QuantPushPlusFriendInviteEntity invite = pendingInvite(); invite.setInviteStatus("BOUND"); invite.setBoundBindingId(12L);
        when(inviteDao.selectOne(any())).thenReturn(invite);
        QuantPushPlusFriendInviteService.CallbackResult result = service.bindCallback(callback());
        assertTrue(result.isHandled()); assertFalse(result.isShouldTest()); verifyNoInteractions(bindingService);
    }

    private QuantPushPlusFriendInviteEntity pendingInvite() {
        QuantPushPlusFriendInviteEntity invite = new QuantPushPlusFriendInviteEntity(); invite.setInviteId(1L);
        invite.setEmployeeId(8L); invite.setInviteCode("random-code"); invite.setInviteStatus("PENDING");
        invite.setExpireTime(LocalDateTime.now().plusMinutes(10)); return invite;
    }
    private QuantPushPlusFriendCallbackForm callback() {
        QuantPushPlusFriendCallbackForm form = new QuantPushPlusFriendCallbackForm(); form.setEvent("add_friend"); form.setQrCode("random-code");
        QuantPushPlusFriendCallbackForm.FriendInfo friend = new QuantPushPlusFriendCallbackForm.FriendInfo();
        friend.setFriendId(5L); friend.setNickName("测试用户"); friend.setToken("friend-secret-token"); form.setFriendInfo(friend); return form;
    }
}
