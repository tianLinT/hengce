package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** PushPlus 管理员运营概览：绑定覆盖、最近发送成功率和失败原因聚合。 */
@Data
public class QuantPushPlusOpsOverviewVO {

    private Integer windowHours;
    private Integer bindingCount;
    private Integer enabledBindingCount;
    private Integer verifiedBindingCount;
    private Integer totalCount;
    private Integer sentCount;
    private Integer failedCount;
    private Integer pendingCount;
    private Integer expiredCount;
    private Integer pendingRetryCount;
    private BigDecimal successRatePct;
    private List<QuantPushPlusBindingVO> bindings = new ArrayList<>();
    private List<FailureReasonVO> failureReasons = new ArrayList<>();

    @Data
    public static class FailureReasonVO {
        private String reason;
        private String providerCode;
        private String providerMessage;
        private Integer count;
        private LocalDateTime latestTime;
        private String latestTitle;
    }
}
