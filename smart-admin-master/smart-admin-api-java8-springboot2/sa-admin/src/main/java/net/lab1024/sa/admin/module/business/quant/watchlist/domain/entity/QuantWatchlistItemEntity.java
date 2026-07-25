package net.lab1024.sa.admin.module.business.quant.watchlist.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_watchlist_item")
/**
 * 自选分组中的证券条目实体。
 *
 * <p>同一分组内同一证券只应保留一条记录。</p>
 */
public class QuantWatchlistItemEntity {
    /** 自选条目主键。 */
    @TableId(type = IdType.AUTO)
    private Long itemId;
    /** 所属自选分组主键。 */
    private Long groupId;
    /** 关联的证券主键。 */
    private Long securityId;
    /** 分组内显示顺序。 */
    private Integer sort;
    /** 用户对该标的的备注。 */
    private String remark;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
