package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 股票行业归属有效期历史，训练时按评分日读取，避免当前行业倒灌历史。 */
@Data
@TableName("t_quant_security_industry_history")
public class QuantSecurityIndustryHistoryEntity {
    @TableId(type = IdType.AUTO)
    private Long industryHistoryId;
    private Long securityId;
    private LocalDate effectiveStartDate;
    private LocalDate effectiveEndDate;
    private String industryCode;
    private String industryName;
    private String classification;
    private String industrySource;
    private LocalDate sourceUpdateDate;
    private Boolean reliableFlag;
    private String industryNote;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
