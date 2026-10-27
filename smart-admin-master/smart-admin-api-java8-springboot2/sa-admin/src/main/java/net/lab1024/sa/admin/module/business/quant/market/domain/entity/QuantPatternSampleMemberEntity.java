package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 行业均衡形态验证样本成员。 */
@Data
@TableName("t_quant_pattern_sample_member")
public class QuantPatternSampleMemberEntity {
    @TableId(type = IdType.AUTO)
    private Long memberId;
    private Long taskId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String industryCode;
    private String industryName;
    private String strataKey;
    private String memberStatus;
    private String failureReason;
    private Long reviewId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
