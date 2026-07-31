package net.lab1024.sa.admin.module.business.quant.analysis.client;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexQuoteVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;

/**
 * 指数行情统一入口。
 *
 * <p>优先读取本地AKShare聚合服务；服务未启动、上游异常或返回空数据时，
 * 自动降级到原东方财富直连接口，保证看盘和回测共享相同的数据源策略。</p>
 */
@Slf4j
@Service
public class QuantIndexClient {

    @Resource
    private AkshareIndexClient akshareIndexClient;

    @Resource
    private EastmoneyIndexClient eastmoneyIndexClient;

    /** 查询主要指数现价，AKShare不可用时自动降级。 */
    public List<IndexQuoteVO> getMajorIndexQuotes() {
        if (akshareIndexClient.isConfigured()) {
            try {
                List<IndexQuoteVO> result = akshareIndexClient.getMajorIndexQuotes();
                if (result != null && !result.isEmpty()) {
                    return result;
                }
                log.warn("AKShare指数现价返回空数据，切换东方财富公开行情");
            } catch (RuntimeException exception) {
                log.warn("AKShare指数现价不可用，切换东方财富公开行情：{}",
                        exception.getMessage());
            }
        }
        return eastmoneyIndexClient.getMajorIndexQuotes();
    }

    /** 查询页面指数走势，AKShare不可用时自动降级。 */
    public IndexTrendVO getIndexTrend(String code, String period) {
        return getIndexTrend(code, period, defaultLimit(period));
    }

    /** 查询较长指数日线，供组合回测计算基准收益使用。 */
    public IndexTrendVO getIndexDailyHistory(String code, int limit) {
        return getIndexTrend(code, "day", Math.max(1, Math.min(limit, 2000)));
    }

    private IndexTrendVO getIndexTrend(String code, String period, int limit) {
        if (akshareIndexClient.isConfigured()) {
            try {
                IndexTrendVO result = akshareIndexClient.getIndexTrend(code, period, limit);
                if (result != null && result.getPoints() != null && !result.getPoints().isEmpty()) {
                    return result;
                }
                log.warn("AKShare指数走势返回空数据，切换东方财富公开行情：{} {}", code, period);
            } catch (RuntimeException exception) {
                log.warn("AKShare指数走势不可用，切换东方财富公开行情：{} {} {}",
                        code, period, exception.getMessage());
            }
        }
        return "day".equals(period) && limit > 180
                ? eastmoneyIndexClient.getIndexDailyHistory(code, limit)
                : eastmoneyIndexClient.getIndexTrend(code, period);
    }

    private int defaultLimit(String period) {
        if ("month".equals(period)) {
            return 120;
        }
        return 180;
    }
}
