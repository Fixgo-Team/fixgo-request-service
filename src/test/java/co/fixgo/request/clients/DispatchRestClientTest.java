package co.fixgo.request.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import co.fixgo.request.config.ClientsConfigAccess;
import co.fixgo.request.config.ClientsProperties;
import co.fixgo.request.exceptions.DependencyUnavailableException;
import co.fixgo.request.exceptions.ZoneNotResolvedException;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.ServiceRequest;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Contrato con dispatch-matchmaking: ruta, método, cuerpo (StartMatchingDTO de dispatch) y token de servicio,
 * y que todo fallo se informe como dependencia no disponible (RNF-12).
 */
class DispatchRestClientTest {

    private MockRestServiceServer server;
    private DispatchRestClient client;

    @BeforeEach
    void setUp() {
        ClientsProperties properties = new ClientsProperties("token-de-servicio", Duration.ofSeconds(2),
                new ClientsProperties.Endpoint("http://dispatch:8087"));
        RestClient.Builder builder = ClientsConfigAccess.restClientBuilder("http://dispatch:8087", properties);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new DispatchRestClient(builder.build());
    }

    private ServiceRequest urgent() {
        ServiceRequest request = new ServiceRequest();
        request.setId(10L);
        request.setServiceTypeId(7L);
        request.setZoneId(3L);
        request.setMode(RequestMode.URGENT);
        request.setLatitude(new BigDecimal("2.927300"));
        request.setLongitude(new BigDecimal("-75.281900"));
        return request;
    }

    @Test
    void requestMatchingSendsTheUrgencyWithTheServiceToken() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-de-servicio"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.requestId").value(10))
                .andExpect(jsonPath("$.serviceTypeId").value(7))
                .andExpect(jsonPath("$.zoneId").value(3))
                .andExpect(jsonPath("$.latitude").value(2.9273))
                .andExpect(jsonPath("$.longitude").value(-75.2819))
                .andRespond(withStatus(HttpStatus.ACCEPTED));

        client.requestMatching(urgent());

        server.verify();
    }

    @Test
    void withdrawOffersCallsTheWithdrawRoute() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings/10/withdraw"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());

        client.withdrawOffers(10L);

        server.verify();
    }

    @Test
    void trackingStartsWithTheProviderClientAndDestinationAndEnds() {
        ServiceRequest request = urgent();
        request.setProviderId(201L);
        request.setClientId(55L);
        server.expect(requestTo("http://dispatch:8087/api/v1/trackings"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-de-servicio"))
                .andExpect(jsonPath("$.requestId").value(10))
                .andExpect(jsonPath("$.providerId").value(201))
                .andExpect(jsonPath("$.clientId").value(55))
                .andExpect(jsonPath("$.latitude").value(2.9273))
                .andRespond(withStatus(HttpStatus.OK));
        server.expect(requestTo("http://dispatch:8087/api/v1/trackings/10/end"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());

        client.startTracking(request);
        client.endTracking(10L);

        server.verify();
    }

    @Test
    void aServerErrorIsReportedAsDependencyUnavailable() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings")).andRespond(withServerError());

        assertThatThrownBy(() -> client.requestMatching(urgent()))
                .isInstanceOf(DependencyUnavailableException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void aRejectedRequestIsReportedAsDependencyUnavailable() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings/10/withdraw"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.withdrawOffers(10L))
                .isInstanceOf(DependencyUnavailableException.class)
                .hasMessageContaining("HTTP 403");
    }

    @Test
    void anUnresolvedZoneAsksTheClientForIt() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"success\":false,\"error\":{\"code\":\"ZONE_NOT_RESOLVED\",\"message\":\"x\"}}"));
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"success\":false,\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"x\"}}"));

        assertThatThrownBy(() -> client.requestMatching(urgent()))
                .isInstanceOfSatisfying(ZoneNotResolvedException.class,
                        e -> assertThat(e.getCode()).isEqualTo("ZONE_NOT_RESOLVED"));
        // Otro 400 es un error de contrato entre servicios: se informa como dependencia no disponible
        assertThatThrownBy(() -> client.requestMatching(urgent())).isInstanceOf(DependencyUnavailableException.class);
    }

    @Test
    void aTimeoutIsReportedAsDependencyUnavailable() {
        server.expect(requestTo("http://dispatch:8087/api/v1/matchings"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.requestMatching(urgent()))
                .isInstanceOf(DependencyUnavailableException.class)
                .hasMessageContaining("No respondió a tiempo");
        assertThat(DispatchRestClient.NAME).isEqualTo("dispatch-matchmaking");
    }
}
