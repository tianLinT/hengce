package net.lab1024.sa.admin.module.business.quant.notification.domain.form;

import lombok.Data;

/** PushPlus新增好友事件回调；好友令牌不得输出到日志。 */
@Data
public class QuantPushPlusFriendCallbackForm {
    private String event;
    private String qrCode;
    private FriendInfo friendInfo;

    @Data
    public static class FriendInfo {
        private String token;
        private Long friendId;
        private Integer isFollow;
        private String nickName;
        private Integer havePhone;
        private String createTime;
        private Integer emailStatus;
    }
}
