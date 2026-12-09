package co.fixgo.request.clients;

import co.fixgo.request.exceptions.DependencyUnavailableException;
import co.fixgo.request.exceptions.ZoneNotResolvedException;
import co.fixgo.request.models.ServiceRequest;
import java.math.BigDecimal;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Cliente REST de dispatch-matchmaking (fixgo-dispatch-matchmaking-service, SRS tabla 24).
 * Cualquier fallo (sin respuesta en 2 s, error 5xx o respuesta inesperada) se informa como dependencia no
 * disponible (RNF-12): la API responde 503 y la operación no se guarda a medias.
 */
public class DispatchRestClient implements DispatchClient {

    static final String NAME = "dispatch-matchmaking";

    private final RestClient restClient;

    public DispatchRestClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Cuerpo que espera POST /api/v1/matchings (StartMatchingDTO de dispatch). */
    record StartMatching(Long requestId, Long serviceTypeId, Long zoneId, BigDecimal latitude, BigDecimal longitude) {
    }

    @Override
    public void requestMatching(ServiceRequest request) {
        StartMatching body = new StartMatching(request.getId(), request.getServiceTypeId(), request.getZoneId(),
                request.getLatitude(), request.getLongitude());
        call("No se pudo registrar la urgencia en el servicio de despacho.", () -> restClient.post()
                .uri("/api/v1/matchings")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public void withdrawOffers(Long requestId) {
        call("No se pudieron retirar las ofertas en el servicio de despacho.", () -> restClient.post()
                .uri("/api/v1/matchings/{requestId}/withdraw", requestId)
                .retrieve()
                .toBodilessEntity());
    }

    /** Cuerpo que espera POST /api/v1/trackings (StartTrackingDTO de dispatch). */
    record StartTracking(Long requestId, Long providerId, Long clientId, BigDecimal latitude, BigDecimal longitude) {
    }

    @Override
    public void startTracking(ServiceRequest request) {
        StartTracking body = new StartTracking(request.getId(), request.getProviderId(), request.getClientId(),
                request.getLatitude(), request.getLongitude());
        call("No se pudo iniciar el seguimiento en el servicio de despacho.", () -> restClient.post()
                .uri("/api/v1/trackings")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public void endTracking(Long requestId) {
        call("No se pudo terminar el seguimiento en el servicio de despacho.", () -> restClient.post()
                .uri("/api/v1/trackings/{requestId}/end", requestId)
                .retrieve()
                .toBodilessEntity());
    }

    private static void call(String message, Runnable request) {
        try {
            request.run();
        } catch (RestClientResponseException ex) {
            // RF2.9 y RNF-14: dispatch no pudo ubicar la zona del punto; la app le pide al cliente municipio y barrio
            if (ex.getStatusCode().value() == 400
                    && ex.getResponseBodyAsString().contains("\"" + ZoneNotResolvedException.CODE + "\"")) {
                throw new ZoneNotResolvedException();
            }
            throw new DependencyUnavailableException(NAME,
                    message + " Respondió HTTP " + ex.getStatusCode().value() + ".", ex);
        } catch (RestClientException ex) {
            throw new DependencyUnavailableException(NAME, message + " No respondió a tiempo.", ex);
        }
    }
}
