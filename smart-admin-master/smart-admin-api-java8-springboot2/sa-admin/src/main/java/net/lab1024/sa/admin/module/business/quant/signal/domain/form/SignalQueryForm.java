package net.lab1024.sa.admin.module.business.quant.signal.domain.form;

import lombok.Data;
import net.lab1024.sa.base.common.domain.PageParam;

import java.time.LocalDate;

@Data
public class SignalQueryForm extends PageParam {
    private LocalDate tradeDate;
    private String signalStage;
    private String signalType;
    private String searchWord;
}
