package net.lab1024.sa.admin.module.business.quant.monitor.domain.form;

import lombok.Data;

import java.util.List;

/** 服务器资源检查脚本上报的 PushPlus 管理员告警。 */
@Data
public class QuantResourceAlertNotifyForm {

    /** 与后端 quant.notification.pushplus.ops-alert-secret 一致。 */
    private String secret;

    /** WARN/CRITICAL。 */
    private String severity;

    private String title;

    /** HTML 内容；为空时后端会根据 alerts 拼接。 */
    private String content;

    /** 去重键；同一窗口内重复上报会被通知服务跳过。 */
    private String dedupKey;

    private String sourceHost;

    private String checkedTime;

    private List<String> alerts;
}