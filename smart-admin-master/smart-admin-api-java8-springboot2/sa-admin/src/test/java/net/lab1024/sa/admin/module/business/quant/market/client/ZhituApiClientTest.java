package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ZhituApiClientTest {

    private final ZhituApiClient client = new ZhituApiClient();

    @Test
    void shouldAcceptObjectAndArrayResponses() {
        JSONObject object = client.parseResponse("{\"p\":11.10}".getBytes(StandardCharsets.UTF_8));
        JSONObject array = client.parseResponse("[{\"t\":\"2026-07-25\",\"h\":12.21,\"l\":9.99}]"
                .getBytes(StandardCharsets.UTF_8));

        assertEquals("11.10", object.getBigDecimal("p").toPlainString());
        assertEquals(1, array.getJSONArray("value").size());
        assertEquals("2026-07-25", array.getJSONArray("value").getJSONObject(0).getString("t"));
    }
}
