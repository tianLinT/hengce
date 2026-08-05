package net.lab1024.sa.admin.module.business.quant.notification.client;

import net.lab1024.sa.admin.module.business.quant.notification.config.PushPlusNotificationConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PushPlusClientTest {

    @Test
    void friendMessageShouldIncludeToWithoutTopic() {
        PushPlusNotificationConfig config = new PushPlusNotificationConfig();
        config.setEnabled(true);
        config.setEndpoint("http://pushplus.test/send");
        config.setMemberToken("administrator-token");
        PushPlusClient client = new PushPlusClient();
        ReflectionTestUtils.setField(client, "config", config);
        client.init();
        RestTemplate restTemplate = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        String expected = "{\"token\":\"administrator-token\",\"to\":\"friend-token\","
                + "\"title\":\"title\",\"content\":\"content\",\"template\":\"html\",\"channel\":\"wechat\"}";
        server.expect(requestTo(config.getEndpoint()))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json(expected, true))
                .andRespond(withSuccess("{\"code\":200,\"msg\":\"ok\",\"data\":\"message-id\"}", MediaType.APPLICATION_JSON));

        PushPlusClient.SendResult result = client.send("MEMBER", "friend-token", "title", "content");
        assertTrue(result.isSuccess());
        server.verify();
    }
}
