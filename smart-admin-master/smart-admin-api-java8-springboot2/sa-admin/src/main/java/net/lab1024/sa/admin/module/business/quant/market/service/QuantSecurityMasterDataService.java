package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/**
 * 标的行业/风格主数据补齐服务。
 *
 * <p>本服务只负责把 t_quant_security 先补成可承载行业仓位、行业/风格分位和行业基准的稳定主表；
 * 不在这里直接生成行业风控结论，避免行业字段覆盖不完整时产生“假风控”。</p>
 */
@Service
public class QuantSecurityMasterDataService {

    @Resource
    private QuantSecurityDao securityDao;

    /**
     * 基于现有缓存/财务指标和代码规则补齐行业与风格。
     */
    @Transactional(rollbackFor = Exception.class)
    public String refreshIndustryStyleFromExistingData() {
        int industryUpdated = securityDao.updateIndustryFromFinancialMetric();
        int styleUpdated = securityDao.updateStyleTagsByRule();
        return "行业/风格主数据补齐完成：行业回填" + industryUpdated + "条，风格标签更新" + styleUpdated
                + "条；人工维护行业不会被覆盖。";
    }

    /**
     * 单标的从知兔公司详情回写行业/概念。人工维护优先级最高，不覆盖 MANUAL 来源。
     */
    public void updateIndustryFromZhitu(Long securityId, String industryName, String conceptNames) {
        if (securityId == null || StringUtils.isBlank(industryName) && StringUtils.isBlank(conceptNames)) {
            return;
        }
        securityDao.updateIndustryAndConcepts(securityId, StringUtils.trimToNull(industryName),
                normalizeConcepts(conceptNames), "ZHITU");
    }

    /**
     * 同步新标的时按证券类型/代码段推断默认风格标签。
     */
    public String inferStyleTag(QuantSecurityEntity security) {
        if (security == null) return "OTHER";
        String type = StringUtils.upperCase(StringUtils.defaultString(security.getSecurityType()));
        String code = StringUtils.defaultString(security.getCode());
        String market = StringUtils.upperCase(StringUtils.defaultString(security.getMarket()));
        if ("ETF".equals(type)) return "ETF";
        if ("INDEX".equals(type)) return "INDEX";
        if ("CONVERTIBLE_BOND".equals(type) || "CBOND".equals(type) || "BOND".equals(type)
                || code.matches("^(11|12)\\d{4}$")) return "CONVERTIBLE_BOND";
        if ("STOCK".equals(type) && code.matches("^(688|689)\\d{3}$")) return "STAR";
        if ("STOCK".equals(type) && code.matches("^(300|301)\\d{3}$")) return "CHINEXT";
        if ("STOCK".equals(type) && ("BJ".equals(market) || code.matches("^(83|87|88|92)\\d{4}$"))) return "BSE";
        if ("STOCK".equals(type)) return "MAIN_BOARD";
        return "OTHER";
    }

    public void fillDefaultMasterData(QuantSecurityEntity security) {
        if (security == null) return;
        if (StringUtils.isBlank(security.getStyleTag())) {
            security.setStyleTag(inferStyleTag(security));
            security.setIndustryUpdateTime(LocalDateTime.now());
        }
    }

    private String normalizeConcepts(String conceptNames) {
        String value = StringUtils.trimToNull(conceptNames);
        if (value == null) return null;
        value = value.replace('，', ',').replace('、', ',').replace(';', ',').replace('；', ',');
        return StringUtils.abbreviate(value, 500);
    }
}