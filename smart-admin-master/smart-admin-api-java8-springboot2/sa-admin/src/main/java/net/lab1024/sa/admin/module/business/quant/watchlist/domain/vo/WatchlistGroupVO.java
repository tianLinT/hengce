package net.lab1024.sa.admin.module.business.quant.watchlist.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WatchlistGroupVO {
    private Long groupId;
    private String groupName;
    private Integer sort;
    private Boolean defaultFlag;
    private String remark;
    private Long itemCount;
    private LocalDateTime updateTime;
}
