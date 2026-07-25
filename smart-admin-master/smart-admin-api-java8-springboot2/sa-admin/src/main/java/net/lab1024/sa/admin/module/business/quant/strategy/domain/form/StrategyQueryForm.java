package net.lab1024.sa.admin.module.business.quant.strategy.domain.form;

import lombok.Data;
import net.lab1024.sa.base.common.domain.PageParam;

@Data
public class StrategyQueryForm extends PageParam {
    private String searchWord;
    private Boolean enabledFlag;
}
