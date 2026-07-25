package net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_watchlist_group")
/**
 * 用户自选分组实体，用于按主题或用途组织关注标的。
 */
public class QuantWatchlistGroupEntity {
    /** 自选分组主键。 */
    @TableId(type = IdType.AUTO)
    private Long groupId;
    /** 分组所属用户ID。 */
    private Long employeeId;
    /** 分组名称。 */
    private String groupName;
    /** 页面显示顺序，数值越小越靠前。 */
    private Integer sort;
    /** 是否为用户默认分组。 */
    private Boolean defaultFlag;
    /** 分组备注。 */
    private String remark;
    /** 软删除标记。 */
    private Boolean deletedFlag;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
