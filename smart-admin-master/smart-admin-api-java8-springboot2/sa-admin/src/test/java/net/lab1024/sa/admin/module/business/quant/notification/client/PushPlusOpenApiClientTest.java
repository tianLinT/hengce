package net.lab1024.sa.admin.module.business.quant.notification.client;

import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PushPlusOpenApiClientTest {

    @Test
    void shouldAcquireAccessKeyAndCreateSingleUseQrCode() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setOpenApiEnabled(true); config.setMemberToken("owner-token"); config.setSecretKey("secret-key");
        config.setCallbackSecret("callback-secret"); config.setAccessKeyEndpoint("http://pushplus.test/access");
        config.setFriendQrCodeEndpoint("http://pushplus.test/qr");
        PushPlusOpenApiClient client = new PushPlusOpenApiClient(); ReflectionTestUtils.setField(client, "config", config); client.init();
        RestTemplate template = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo(config.getAccessKeyEndpoint())).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"code\":200,\"msg\":\"ok\",\"data\":{\"accessKey\":\"access-key\",\"expiresIn\":7200}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://pushplus.test/qr?content=invite-code&second=1800&scanCount=1"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("access-key", "access-key"))
                .andRespond(withSuccess("{\"code\":200,\"msg\":\"ok\",\"data\":{\"qrCodeImgUrl\":\"https://img.test/qr\"}}", MediaType.APPLICATION_JSON));
        PushPlusOpenApiClient.QrCodeResult result = client.createFriendQrCode("invite-code");
        assertTrue(result.isSuccess()); assertEquals("https://img.test/qr", result.getQrCodeUrl()); server.verify();
    }

    @Test
    void shouldAcceptScalarDataReturnedByPushPlus() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setOpenApiEnabled(true); config.setMemberToken("owner-token"); config.setSecretKey("secret-key");
        config.setCallbackSecret("callback-secret"); config.setAccessKeyEndpoint("http://pushplus.test/access");
        config.setFriendQrCodeEndpoint("http://pushplus.test/qr");
        PushPlusOpenApiClient client = new PushPlusOpenApiClient(); ReflectionTestUtils.setField(client, "config", config); client.init();
        RestTemplate template = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo(config.getAccessKeyEndpoint())).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"code\":200,\"msg\":\"ok\",\"data\":\"access-key\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://pushplus.test/qr?content=invite-code&second=1800&scanCount=1"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("access-key", "access-key"))
                .andRespond(withSuccess("{\"code\":200,\"msg\":\"ok\",\"data\":\"https://img.test/qr\"}", MediaType.APPLICATION_JSON));

        PushPlusOpenApiClient.QrCodeResult result = client.createFriendQrCode("invite-code");

        assertTrue(result.isSuccess()); assertEquals("https://img.test/qr", result.getQrCodeUrl()); server.verify();
    }

    @Test
    void shouldAcceptAlternativeObjectFieldNames() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setOpenApiEnabled(true); config.setMemberToken("owner-token"); config.setSecretKey("secret-key");
        config.setCallbackSecret("callback-secret"); config.setAccessKeyEndpoint("http://pushplus.test/access");
        config.setFriendQrCodeEndpoint("http://pushplus.test/qr");
        PushPlusOpenApiClient client = new PushPlusOpenApiClient(); ReflectionTestUtils.setField(client, "config", config); client.init();
        RestTemplate template = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(template).build();
        server.expect(requestTo(config.getAccessKeyEndpoint())).andRespond(withSuccess(
                "{\"code\":200,\"data\":{\"access_key\":\"access-key\",\"expireSeconds\":3600}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://pushplus.test/qr?content=invite-code&second=1800&scanCount=1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":{\"url\":\"https://img.test/qr\"}}", MediaType.APPLICATION_JSON));

        PushPlusOpenApiClient.QrCodeResult result = client.createFriendQrCode("invite-code");

        assertTrue(result.isSuccess()); assertEquals("https://img.test/qr", result.getQrCodeUrl()); server.verify();
    }
}
