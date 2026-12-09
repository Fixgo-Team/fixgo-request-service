package co.fixgo.request.clients;

import co.fixgo.request.models.ServiceRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cliente simulado: acepta todo y solo escribe en el log. ClientsConfig lo usa cuando DISPATCH_BASE_URL no
 * está configurada (desarrollo local y pruebas); con la dirección se usa DispatchRestClient.
 */
public class FakeDispatchClient implements DispatchClient {

    private static final Logger log = LoggerFactory.getLogger(FakeDispatchClient.class);

    @Override
    public void requestMatching(ServiceRequest request) {
        log.info("Dispatch simulado: emparejamiento registrado para la urgencia {}", request.getId());
    }

    @Override
    public void startTracking(ServiceRequest request) {
        log.info("Dispatch simulado: seguimiento iniciado para la solicitud {}", request.getId());
    }

    @Override
    public void endTracking(Long requestId) {
        log.info("Dispatch simulado: seguimiento terminado para la solicitud {}", requestId);
    }

    @Override
    public void withdrawOffers(Long requestId) {
        log.info("Dispatch simulado: ofertas retiradas de la solicitud {}", requestId);
    }
}
