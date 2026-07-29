package net.lab1024.sa.admin.module.business.quant.analysis.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** ETF 资金与机构持仓公开数据源配置。 */
@Data
@Component
@ConfigurationProperties(prefix = "etf-capital-data")
public class EtfCapitalDataConfig {

    /** 是否启用第三方公开 ETF 资金数据。 */
    private boolean enabled = true;

    /** 公开只读站点根地址，可替换为后续自建数据服务。 */
    private String baseUrl = "https://forgpt-d0g49jg3794cda582-1456017603.tcloudbaseapp.com";

    /** 后端内存缓存分钟数，降低对第三方站点的依赖和访问频率。 */
    private int cacheMinutes = 30;
}
