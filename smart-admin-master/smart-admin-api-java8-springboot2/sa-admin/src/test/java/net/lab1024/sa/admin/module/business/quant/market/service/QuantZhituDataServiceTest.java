package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituIntradayDailyKVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QuantZhituDataServiceTest {

    @Test
    void shouldParseIntradayDailyKFromArrayPayload() {
        QuantZhituDataService service = new QuantZhituDataService();
        JSONObject root = new JSONObject();
        root.put("value", JSON.parseArray("[{\"t\":\"2026-07-26\",\"o\":10.1,\"h\":10.8,\"l\":9.9,\"c\":10.6,\"v\":120000}]") );

        ZhituIntradayDailyKVO result = service.parseIntradayDailyK(root);

        assertEquals("2026-07-26", result.getTradeDate().toString());
        assertEquals("10.6", result.getClosePrice().stripTrailingZeros().toPlainString());
        assertFalse(result.isClosed());
    }
}
