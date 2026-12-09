package co.fixgo.request.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;

import co.fixgo.request.clients.DispatchRestClient;
import co.fixgo.request.clients.FakeDispatchClient;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Sin la dirección de dispatch se usa el cliente simulado (desarrollo local); con ella, el REST real.
 */
class ClientsConfigTest {

    private final ClientsConfig config = new ClientsConfig();

    @Test
    void withoutABaseUrlTheFakeClientIsUsed() {
        assertThat(config.dispatchClient(new ClientsProperties(null, null, null))).isInstanceOf(FakeDispatchClient.class);
        assertThat(config.dispatchClient(new ClientsProperties("", null, new ClientsProperties.Endpoint("  "))))
                .isInstanceOf(FakeDispatchClient.class);
    }

    @Test
    void withABaseUrlTheRestClientIsUsed() {
        ClientsProperties properties = new ClientsProperties("t", null, new ClientsProperties.Endpoint("http://dispatch:8087"));

        assertThat(config.dispatchClient(properties)).isInstanceOf(DispatchRestClient.class);
        assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    void withoutATokenNoAuthorizationHeaderIsSent() {
        RestClient.Builder builder = ClientsConfig.restClientBuilder("http://dispatch:8087",
                new ClientsProperties("", null, null));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings/1/withdraw"))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withNoContent());

        new DispatchRestClient(builder.build()).withdrawOffers(1L);

        server.verify();
    }
}
