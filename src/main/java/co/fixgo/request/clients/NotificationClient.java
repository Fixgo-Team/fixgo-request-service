package co.fixgo.request.clients;

import co.fixgo.request.models.Message;
import co.fixgo.request.models.Quote;
import co.fixgo.request.models.ServiceRequest;
import java.util.List;

/**
 * Lo que este servicio le pide a fixgo-notification-service (RF5.1).
 * Un fallo al notificar no debe perder la solicitud (RNF-12): las implementaciones no lanzan excepciones.
 */
public interface NotificationClient {

    /** Avisa que se creó una solicitud nueva. */
    void notifyRequestCreated(ServiceRequest request);

    /** Avisa que una solicitud cambió de estado. */
    void notifyStatusChanged(ServiceRequest request);

    /** Avisa al cliente que un profesional cotizó su solicitud programada (RF3.7, RF5.1). */
    void notifyQuoteReceived(ServiceRequest request, Quote quote);

    /** Avisa al cliente que nadie aceptó su urgencia, para que la convierta a programada o la cancele (RF3.6). */
    void notifyUrgentUnanswered(ServiceRequest request);

    /** Avisa a la otra parte de la conversación que tiene un mensaje nuevo (RF5.4, RF5.1). */
    void notifyMessage(ServiceRequest request, Message message);

    /** Avisa a los profesionales candidatos de una solicitud programada nueva (RN-02). */
    void notifyProviders(ServiceRequest request, List<Long> providerIds);
}
