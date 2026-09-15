package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;

/** 日K远程拉取结果，供批量落库阶段复用。 */
@Data
@AllArgsConstructor
public class KlineFetchResultDTO {

    private QuantSecurityEntity security;
    private KlineQueryForm form;
    private QuantKlineDataResultDTO remoteResult;
}
