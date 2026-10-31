package net.lab1024.sa.admin.module.business.quant.market.client;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityStatusHistoryBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AkshareSecurityDataClientTest {

    @Test
    void shouldApplyBoundedHttpTimeouts() {
        RestTemplate minimums = AkshareSecurityDataClient.createRestTemplate(10, 10);
        SimpleClientHttpRequestFactory minimumFactory =
                (SimpleClientHttpRequestFactory) minimums.getRequestFactory();
        assertEquals(1000, ReflectionTestUtils.getField(minimumFactory, "connectTimeout"));
        assertEquals(20000, ReflectionTestUtils.getField(minimumFactory, "readTimeout"));

        RestTemplate configured = AkshareSecurityDataClient.createRestTemplate(3500, 60000);
        SimpleClientHttpRequestFactory configuredFactory =
                (SimpleClientHttpRequestFactory) configured.getRequestFactory();
        assertEquals(3500, ReflectionTestUtils.getField(configuredFactory, "connectTimeout"));
        assertEquals(60000, ReflectionTestUtils.getField(configuredFactory, "readTimeout"));
    }

    @Test
    void shouldParseOfficialDelistingDateFromUniverseItem() {
        JSONObject item = JSON.parseObject("{\"symbol\":\"000003.SZ\",\"code\":\"000003\","
                + "\"name\":\"PT金田Ａ\",\"type\":\"STOCK\",\"exchange\":\"SZ\","
                + "\"listingDate\":\"1991-01-14\",\"delistingDate\":\"2002-06-14\","
                + "\"delistingStatus\":\"DELISTED\",\"listedFlag\":false}");

        TickFlowInstrumentDTO result = AkshareSecurityDataClient.parseInstrument(item);

        assertEquals(LocalDate.of(1991, 1, 14), result.getListingDate());
        assertEquals(LocalDate.of(2002, 6, 14), result.getDelistingDate());
        assertEquals("DELISTED", result.getDelistingStatus());
        assertFalse(result.getListedFlag());
    }

    @Test
    void shouldParseBaoStockStatusHistoryBatchWithoutDroppingFailures() {
        JSONObject root = JSON.parseObject("{"
                + "\"provider\":\"BaoStock\","
                + "\"source\":\"BaoStock historical isST\","
                + "\"startDate\":\"2022-01-01\","
                + "\"endDate\":\"2022-01-31\","
                + "\"requestedCount\":2,\"succeededCount\":1,\"failedCount\":1,"
                + "\"warnings\":[\"000001.SZ:no coverage\"],"
                + "\"items\":["
                + "{\"symbol\":\"600000.SH\",\"firstObservationDate\":\"2022-01-04\","
                + "\"lastObservationDate\":\"2022-01-28\",\"error\":null,\"segments\":["
                + "{\"effectiveStartDate\":\"2022-01-04\",\"effectiveEndDate\":\"2022-01-05\","
                + "\"listedFlag\":true,\"stFlag\":false},"
                + "{\"effectiveStartDate\":\"2022-01-06\",\"effectiveEndDate\":\"2022-01-28\","
                + "\"listedFlag\":true,\"stFlag\":true}]},"
                + "{\"symbol\":\"000001.SZ\",\"segments\":[],\"error\":\"no coverage\"}]}"
        );

        QuantSecurityStatusHistoryBatchDTO result =
                AkshareSecurityDataClient.parseSecurityStatusHistories(root);

        assertEquals("BaoStock", result.getProvider());
        assertEquals(LocalDate.of(2022, 1, 1), result.getStartDate());
        assertEquals(LocalDate.of(2022, 1, 31), result.getEndDate());
        assertEquals(2, result.getRequestedCount());
        assertEquals(1, result.getSucceededCount());
        assertEquals(1, result.getFailedCount());
        assertEquals(1, result.getWarnings().size());
        assertEquals(2, result.getItems().size());

        QuantSecurityStatusHistoryBatchDTO.SecurityHistoryItem success = result.getItems().get(0);
        assertEquals(LocalDate.of(2022, 1, 4), success.getFirstObservationDate());
        assertEquals(LocalDate.of(2022, 1, 28), success.getLastObservationDate());
        assertNull(success.getError());
        assertEquals(2, success.getSegments().size());
        assertFalse(success.getSegments().get(0).getStFlag());
        assertTrue(success.getSegments().get(1).getStFlag());
        assertTrue(success.getSegments().get(1).getListedFlag());
        assertEquals("no coverage", result.getItems().get(1).getError());
        assertTrue(result.getItems().get(1).getSegments().isEmpty());
    }

    @Test
    void shouldParsePerSymbolExchangeProvider() {
        JSONObject root = JSON.parseObject("{"
                + "\"provider\":\"EXCHANGE\",\"startDate\":\"2024-01-01\",\"endDate\":\"2024-12-31\","
                + "\"items\":["
                + "{\"symbol\":\"000001.SZ\",\"provider\":\"SZSE\",\"segments\":[]},"
                + "{\"symbol\":\"600000.SH\",\"provider\":\"SSE\",\"segments\":[]}]}"
        );

        QuantSecurityStatusHistoryBatchDTO result =
                AkshareSecurityDataClient.parseSecurityStatusHistories(root);

        assertEquals("EXCHANGE", result.getProvider());
        assertEquals("SZSE", result.getItems().get(0).getProvider());
        assertEquals("SSE", result.getItems().get(1).getProvider());
    }

    @Test
    void shouldAcceptCombinedExchangeStatusHistoryProvider() {
        assertTrue(AkshareSecurityDataClient.isStatusHistoryProvider("EXCHANGE"));
        assertTrue(AkshareSecurityDataClient.isStatusHistoryProvider("BaoStock"));
        assertFalse(AkshareSecurityDataClient.isStatusHistoryProvider("AKShare"));
    }

    @Test
    void shouldNotOpenServiceWideCircuitForPerSymbolDailyKlineHttpFailure() {
        assertFalse(AkshareSecurityDataClient.shouldRecordHttpFailure("DAILY_KLINE"));
        assertTrue(AkshareSecurityDataClient.shouldRecordHttpFailure("SECURITY_UNIVERSE"));
    }

    @Test
    void nullResponseShouldProduceEmptyBatch() {
        QuantSecurityStatusHistoryBatchDTO result =
                AkshareSecurityDataClient.parseSecurityStatusHistories(null);

        assertNull(result.getProvider());
        assertTrue(result.getItems().isEmpty());
        assertTrue(result.getWarnings().isEmpty());
    }
}
