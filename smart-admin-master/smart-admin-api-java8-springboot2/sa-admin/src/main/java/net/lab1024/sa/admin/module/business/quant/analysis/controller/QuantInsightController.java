package net.lab1024.sa.admin.module.business.quant.analysis.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.alibaba.fastjson.JSONObject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import net.lab1024.sa.admin.module.business.quant.analysis.client.AkshareInsightClient;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantCompanyInsightService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/**
 * 一体化看盘与资讯研究接口。
 *
 * <p>统一为PC端和移动端提供AKShare公开数据，不参与量化评分，
 * 也不会触发交易委托。</p>
 */
@RestController
@RequestMapping("/quant/insight")
@Tag(name = "行情中心-看盘与资讯研究")
public class QuantInsightController {

    @Resource
    private AkshareInsightClient insightClient;
    @Resource
    private QuantCompanyInsightService companyInsightService;

    @GetMapping("/market/{view}")
    @Operation(summary = "查询看盘数据", description = "支持市场热度、资金流向、盘中异动和涨停复盘。")
    @SaCheckPermission("quant:insight:query")
    public ResponseDTO<JSONObject> market(@PathVariable String view,
                                          @RequestParam(required = false) String scope,
                                          @RequestParam(required = false) String tradeDate,
                                          @RequestParam(required = false) String changeType,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return ResponseDTO.ok(insightClient.getMarket(
                view, scope, tradeDate, changeType, limit, forceRefresh
        ));
    }

    @GetMapping("/company/{symbol}")
    @Operation(summary = "查询个股研究资料", description = "查询公司资料、财务指标、盈利预测、研报和公告。")
    @SaCheckPermission("quant:insight:query")
    public ResponseDTO<JSONObject> company(@PathVariable String symbol,
                                           @RequestParam(required = false) String view,
                                           @RequestParam(required = false) Integer limit,
                                           @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return ResponseDTO.ok(companyInsightService.getCompany(symbol, view, limit, forceRefresh));
    }

    @GetMapping("/news")
    @Operation(summary = "查询财经快讯", description = "支持AKShare聚合、东方财富、财联社、新浪、富途和同花顺来源。")
    @SaCheckPermission("quant:insight:query")
    public ResponseDTO<JSONObject> news(@RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String keywords,
                                        @RequestParam(required = false) String tradeDate,
                                        @RequestParam(required = false) String source,
                                        @RequestParam(required = false) Integer limit,
                                        @RequestParam(defaultValue = "false") boolean forceRefresh) {
        return ResponseDTO.ok(insightClient.getNews(
                keyword, keywords, tradeDate, source, limit, forceRefresh
        ));
    }
}
