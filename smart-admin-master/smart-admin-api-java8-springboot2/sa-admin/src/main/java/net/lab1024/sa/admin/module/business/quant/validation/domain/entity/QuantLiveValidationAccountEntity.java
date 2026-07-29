package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 人工实盘验证账户实体，用于将真实成交与模拟账户结果进行对照验证。
 */
@Data
@TableName("t_quant_live_validation_account")
public class QuantLiveValidationAccountEntity {
    /**
     * 实盘验证账户主键或关联账户ID。
     */
    @TableId(type = IdType.AUTO)
    private Long validationAccountId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 用于对照的模拟交易账户ID。
     */
    private Long paperAccountId;
    /**
     * 实盘验证账户名称。
     */
    private String accountName;
    /**
     * 券商账户别名，不保存真实账号和密码。
     */
    private String brokerAlias;
    /**
     * 开始实盘验证时登记的初始资金。
     */
    private BigDecimal initialCapital;
    /**
     * 当前验证阶段允许使用的资金比例。
     */
    private Integer capitalStagePct;
    /**
     * 当前资金验证阶段开始日期。
     */
    private LocalDate stageStartDate;
    /**
     * 验证账户状态。
     */
    private String accountStatus;
    /**
     * 补充说明。
     */
    private String note;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
