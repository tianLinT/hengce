package net.lab1024.sa.admin.module.business.quant.analysis.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.EtfCapitalOverviewVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantEtfCapitalServiceTest {

    private final QuantEtfCapitalService service = new QuantEtfCapitalService();

    @Test
    void shouldCalculatePersistentSubscriptionAndPriceFlowDivergence() {
        JSONObject payload = payload(30, 10, true);

        EtfCapitalOverviewVO.EtfVO result = service.calculateSummary(universeItem(), payload);

        assertEquals(new BigDecimal("5.0000"), result.getFlow5dYi());
        assertEquals(new BigDecimal("20.0000"), result.getFlow20dYi());
        assertEquals("持续净申购", result.getFlowSignal());
        assertEquals("价格回落但资金净申购", result.getDivergenceSignal());
        assertTrue(result.getCapitalTemperature() >= 75);
    }

    @Test
    void shouldUseEstimatedAveragePriceForFlowAmount() {
        JSONObject payload = payload(5, 0, false);
        payload.getJSONArray("series").getJSONObject(4).put("qfq_delta_units_yi", "2");
        payload.getJSONArray("series").getJSONObject(4).put("etf_qfq_avg_price_est", "3.5");

        EtfCapitalOverviewVO.EtfVO result = service.calculateSummary(universeItem(), payload);

        assertEquals(new BigDecimal("7.0000"), result.getDailyFlowAmountYi());
    }

    private JSONObject universeItem() {
        JSONObject item = new JSONObject();
        item.put("code", "510300");
        item.put("name", "沪深300ETF");
        item.put("exchange", "SH");
        item.put("display_group", "宽基/沪深300");
        item.put("dashboard_eligible", true);
        item.put("latest_report_date", "2025-12-31");
        item.put("latest_combined_ratio_pct", "82.76");
        item.put("latest_combined_value_yi", "3494.0764");
        return item;
    }

    private JSONObject payload(int count, int negativeCount, boolean fallingAtEnd) {
        JSONObject payload = new JSONObject();
        JSONObject meta = new JSONObject();
        meta.put("latest_series_date", "2026-07-27");
        payload.put("meta", meta);
        JSONArray series = new JSONArray();
        for (int i = 0; i < count; i++) {
            JSONObject row = new JSONObject();
            row.put("date", String.format("2026-06-%02d", i + 1));
            BigDecimal close = fallingAtEnd && i >= count - 6
                    ? BigDecimal.valueOf(20 - (i - (count - 6)))
                    : BigDecimal.valueOf(10 + i * 0.1);
            row.put("etf_qfq_close", close);
            row.put("etf_qfq_avg_price_est", BigDecimal.ONE);
            row.put("qfq_total_units_yi", BigDecimal.valueOf(100 + i));
            row.put("qfq_delta_units_yi", i < negativeCount ? BigDecimal.ONE.negate() : BigDecimal.ONE);
            series.add(row);
        }
        payload.put("series", series);
        return payload;
    }
}
