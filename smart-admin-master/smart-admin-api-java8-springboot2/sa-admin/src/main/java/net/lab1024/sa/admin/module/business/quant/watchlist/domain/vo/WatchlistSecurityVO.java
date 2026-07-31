package net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo;

import lombok.Data;

/**
 * 当前登录用户的自选标的摘要，用于研究页等轻量标的选择场景。
 */
@Data
public class WatchlistSecurityVO {

    /** 自选分组主键。 */
    private Long groupId;
    /** 自选分组名称。 */
    private String groupName;
    /** 证券主键。 */
    private Long securityId;
    /** 标准证券代码，例如600000.SH。 */
    private String symbol;
    /** 证券名称。 */
    private String securityName;
    /** 证券类型，例如STOCK、ETF。 */
    private String securityType;
}
