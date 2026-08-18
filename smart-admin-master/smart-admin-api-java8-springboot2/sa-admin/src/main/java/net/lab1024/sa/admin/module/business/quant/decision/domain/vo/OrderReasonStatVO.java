package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

/** 回测委托按状态和原因聚合后的统计，用于解释未成交或部分成交主要卡在哪里。 */
@Data
public class OrderReasonStatVO {
    private String status;
    private String reason;
    private Integer count;
}