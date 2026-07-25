package net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;

@Data
@EqualsAndHashCode(callSuper = true)
public class WatchlistQuoteVO extends RealtimeQuoteVO {
    private Long itemId;
    private Long groupId;
    private Integer sort;
    private String remark;
}
