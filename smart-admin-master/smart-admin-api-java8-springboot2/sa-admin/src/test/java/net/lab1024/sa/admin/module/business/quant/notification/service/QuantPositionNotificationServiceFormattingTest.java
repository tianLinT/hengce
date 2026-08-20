package net.lab1024.sa.admin.module.business.quant.notification.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPositionNotificationServiceFormattingTest {

    @Test
    void titleShouldExposeRiskActionAndSecurityAtFirstGlance() throws Exception {
        QuantIntradayDecisionVO decision = decision();
        QuantPositionNotificationPolicy.Event event = new QuantPositionNotificationPolicy.Event(
                "REDUCE_POSITION", "减仓提醒", "HIGH");
        QuantPositionNotificationService service = new QuantPositionNotificationService();
        Method method = QuantPositionNotificationService.class.getDeclaredMethod(
                "buildTitle", QuantIntradayDecisionVO.class, QuantPositionNotificationPolicy.Event.class, String.class);
        method.setAccessible(true);
        assertEquals("【风险预警·减仓】邮储银行 601658.SH", method.invoke(service, decision, event, "现有持仓"));
    }

    @Test
    void contentShouldPutActionableSummaryBeforeScoresAndReasons() throws Exception {
        QuantIntradayDecisionVO decision = decision();
        decision.setActionLabel("建议减仓三成");
        QuantPositionNotificationPolicy.Event event = new QuantPositionNotificationPolicy.Event(
                "REDUCE_POSITION", "减仓提醒", "HIGH");
        QuantPositionNotificationService service = new QuantPositionNotificationService();
        Method method = QuantPositionNotificationService.class.getDeclaredMethod(
                "buildContent", QuantIntradayDecisionVO.class, QuantPositionNotificationPolicy.Event.class, String.class);
        method.setAccessible(true);
        String content = (String) method.invoke(service, decision, event, "现有持仓");
        assertTrue(content.contains("建议减仓三成"));
        assertTrue(content.contains("数量 300，参考金额约 1560 元"));
        assertTrue(content.indexOf("操作建议") < content.indexOf("日线/盘中评分"));
    }

    private QuantIntradayDecisionVO decision() {
        QuantIntradayDecisionVO result = new QuantIntradayDecisionVO();
        result.setSecurityName("邮储银行"); result.setSymbol("601658.SH");
        result.setCurrentPrice(new BigDecimal("5.20"));
        result.setHeldQuantity(new BigDecimal("1000"));
        result.setAvailableQuantity(new BigDecimal("1000"));
        result.setRecommendedTradeQuantity(new BigDecimal("300"));
        result.setRecommendedTradeAmount(new BigDecimal("1560"));
        result.setDailyScore(62); result.setIntradayScore(48);
        result.setExecutable(true);
        return result;
    }
}
