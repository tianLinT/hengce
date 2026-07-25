package net.lab1024.sa.admin.module.business.quant.watchlist.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.NotNull;

@Data
public class WatchlistItemAddForm {
    @NotNull(message = "自选分组不能为空")
    private Long groupId;
    @NotNull(message = "标的不能为空")
    private Long securityId;
    private Integer sort = 0;
    @Length(max = 255, message = "备注最多255个字符")
    private String remark;
}
