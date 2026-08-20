package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 标的主数据同步明细，记录单个标的新增、更新、跳过或失败原因。
 */
@Data
@TableName("t_quant_security_sync_detail")
public class QuantSecuritySyncDetailEntity {

    @TableId(type = IdType.AUTO)
    private Long detailId;

    private Long taskId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private String market;

    /** INSERT/UPDATE/SKIP/FAILED。 */
    private String syncAction;

    /** 本次发生变化的字段，多个用逗号分隔。 */
    private String changeFields;

    /** 失败或跳过说明。 */
    private String errorMessage;

    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
}
