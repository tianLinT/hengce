package net.lab1024.sa.admin.module.business.quant.watchlist.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.NotBlank;

@Data
public class WatchlistGroupSaveForm {
    private Long groupId;
    @NotBlank(message = "分组名称不能为空")
    @Length(max = 60, message = "分组名称最多60个字符")
    private String groupName;
    private Integer sort = 0;
    @Length(max = 255, message = "备注最多255个字符")
    private String remark;
}
