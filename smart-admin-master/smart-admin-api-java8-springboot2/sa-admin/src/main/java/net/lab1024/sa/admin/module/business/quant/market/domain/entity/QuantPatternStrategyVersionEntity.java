package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;

import java.time.LocalDateTime;

/** K线形态参数版本及其验证、发布审计信息。 */
@Data
@TableName("t_quant_pattern_strategy_version")
public class QuantPatternStrategyVersionEntity {

    @TableId(type = IdType.AUTO)
    private Long versionId;
    private Integer versionNo;
    private String versionName;
    private String status;
    private Boolean activeFlag;
    private Long baseVersionId;
    private String configVersion;
    private String validatedConfigVersion;
    private String configJson;
    private String changeReason;
    private Long validationRunId;
    private String validationStatus;
    private String validationNote;
    private Long createdBy;
    private Long publishedBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime publishTime;

    /** 解析后的完整参数快照，仅用于接口返回。 */
    @TableField(exist = false)
    private QuantPatternStrategyConfig parameters;
    /** 当前版本是否满足发布门禁，仅用于接口返回。 */
    @TableField(exist = false)
    private Boolean publishAllowed;
    /** 当前不能发布的具体原因，仅用于接口返回。 */
    @TableField(exist = false)
    private String publishBlockReason;
}