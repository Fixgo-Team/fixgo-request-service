package co.fixgo.request.clients;

import co.fixgo.request.models.Message;
import co.fixgo.request.models.Quote;
import co.fixgo.request.models.ServiceRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Implementación TEMPORAL mientras fixgo-notification-service publica su API: solo escribe en el log.
 * Se reemplaza por NotificationRestClient sin tocar RequestServiceImpl.
 */
@Component
public class FakeNotificationClient implements NotificationClient {

    private static final Logger log = LoggerFactory.getLogger(FakeNotificationClient.class);

    @Override
    public void notifyRequestCreated(ServiceRequest request) {
        log.info("Notificación simulada: nueva solicitud {} ({}) para el subservicio {}",
                request.getId(), request.getMode(), request.getServiceTypeId());
    }

    @Override
    public void notifyStatusChanged(ServiceRequest request) {
        log.info("Notificación simulada: la solicitud {} pasó a {}", request.getId(), request.getStatus());
    }

    @Override
    public void notifyQuoteReceived(ServiceRequest request, Quote quote) {
        log.info("Notificación simulada: la solicitud {} recibió la cotización {} del profesional {}",
                request.getId(), quote.getId(), quote.getProviderId());
    }

    @Override
    public void notifyUrgentUnanswered(ServiceRequest request) {
        log.info("Notificación simulada: nadie aceptó la urgencia {}; el cliente {} puede convertirla o cancelarla",
                request.getId(), request.getClientId());
    }

    @Override
    public void notifyMessage(ServiceRequest request, Message message) {
        log.info("Notificación simulada: mensaje nuevo en la solicitud {} (conversación con el profesional {})",
                request.getId(), message.getProviderId());
    }

    @Override
    public void notifyProviders(ServiceRequest request, List<Long> providerIds) {
        log.info("Notificación simulada: la solicitud {} se avisó a {} profesionales", request.getId(), providerIds.size());
    }
}
