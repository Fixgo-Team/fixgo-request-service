package co.fixgo.request.services.impl;

import co.fixgo.request.clients.CatalogClient;
import co.fixgo.request.clients.DispatchClient;
import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.clients.ProviderDirectory;
import co.fixgo.request.clients.ServiceTypeInfo;
import co.fixgo.request.dto.CancelRequestDTO;
import co.fixgo.request.dto.ChangeStatusDTO;
import co.fixgo.request.dto.ConvertRequestDTO;
import co.fixgo.request.dto.CreateRequestDTO;
import co.fixgo.request.dto.DateSlotDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.dto.StatusChangeDTO;
import co.fixgo.request.dto.UpdateRequestDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.DependencyUnavailableException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.InvalidRequestDataException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.mappers.RequestMapper;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDateSlot;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.policies.RequestPolicy;
import co.fixgo.request.policies.RequestTransitionPolicy;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.RequestDateSlotRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.RequestJournal;
import co.fixgo.request.services.RequestService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reglas de negocio de las solicitudes. Las dependencias llegan por constructor (RNF-30),
 * y el catálogo y las notificaciones se usan a través de interfaces (principio D de SOLID).
 */
@Service
public class RequestServiceImpl implements RequestService {

    private static final Logger log = LoggerFactory.getLogger(RequestServiceImpl.class);

    /** Los filtros por fecha del historial (RF4.5) usan la hora de Colombia. */
    static final ZoneId COLOMBIA = ZoneId.of("America/Bogota");

    private final ServiceRequestRepository serviceRequestRepository;
    private final RequestDateSlotRepository slotRepository;
    private final QuoteRepository quoteRepository;
    private final RequestMapper requestMapper;
    private final CatalogClient catalogClient;
    private final NotificationClient notificationClient;
    private final DispatchClient dispatchClient;
    private final ProviderDirectory providerDirectory;
    private final RequestTransitionPolicy transitionPolicy;
    private final List<RequestPolicy> policies;
    private final RequestJournal journal;
    private final StatusChangeRepository statusHistory;
    private final Clock clock;

    public RequestServiceImpl(ServiceRequestRepository serviceRequestRepository,
                              RequestDateSlotRepository slotRepository,
                              QuoteRepository quoteRepository,
                              RequestMapper requestMapper,
                              CatalogClient catalogClient,
                              NotificationClient notificationClient,
                              DispatchClient dispatchClient,
                              ProviderDirectory providerDirectory,
                              RequestTransitionPolicy transitionPolicy,
                              List<RequestPolicy> policies,
                              RequestJournal journal,
                              StatusChangeRepository statusHistory,
                              Clock clock) {
        this.serviceRequestRepository = serviceRequestRepository;
        this.slotRepository = slotRepository;
        this.quoteRepository = quoteRepository;
        this.requestMapper = requestMapper;
        this.catalogClient = catalogClient;
        this.notificationClient = notificationClient;
        this.dispatchClient = dispatchClient;
        this.providerDirectory = providerDirectory;
        this.transitionPolicy = transitionPolicy;
        this.policies = policies;
        this.journal = journal;
        this.statusHistory = statusHistory;
        this.clock = clock;
    }

    @Override
    @Transactional
    public RequestResponseDTO create(CreateRequestDTO dto, CurrentActor actor) {
        requireRole(actor, ActorRole.CLIENT);
        ServiceTypeInfo serviceType = catalogClient.findServiceType(dto.getServiceTypeId())
                .orElseThrow(() -> new InvalidRequestDataException("serviceTypeId", "El subservicio no existe."));

        if (!serviceType.active()) {
            throw new BusinessRuleException("SERVICE_TYPE_INACTIVE", "El subservicio no está disponible en este momento.");
        }
        // RN-03: solo se pide en modo urgente un subservicio marcado como urgente
        if (dto.getMode() == RequestMode.URGENT && !serviceType.urgentAllowed()) {
            throw new BusinessRuleException("URGENT_MODE_NOT_ALLOWED", "Este subservicio no admite el modo urgente.");
        }
        validateLocation(dto.getMode(), dto.getAddress(), dto.getLatitude(), dto.getLongitude(), dto.getZoneId());
        if (dto.getMode() == RequestMode.SCHEDULED) {
            validateSlots(dto.getDateSlots());
        }

        ServiceRequest request = requestMapper.toEntity(dto);
        request.setClientId(actor.userId());
        policies.forEach(policy -> policy.validate(request, serviceType));
        // Anexo A.4: una urgencia empieza en PENDING y una programada en OPEN
        request.setStatus(dto.getMode() == RequestMode.URGENT ? RequestStatus.PENDING : RequestStatus.OPEN);
        // RN-09: en una urgencia el valor acordado es el precio de referencia vigente al crear
        if (dto.getMode() == RequestMode.URGENT) {
            request.setAgreedValue(serviceType.referencePrice());
        }

        ServiceRequest saved = serviceRequestRepository.save(request);
        journal.statusChanged(saved, null, actor, null);
        List<RequestDateSlot> slots = List.of();
        if (saved.getMode() == RequestMode.URGENT) {
            // RNF-12: si dispatch no responde, el error deshace la transacción y no queda una urgencia pendiente
            dispatchClient.requestMatching(saved);
        } else {
            slots = slotRepository.saveAll(requestMapper.toSlots(saved.getId(), dto.getDateSlots()));
            notifyCandidateProviders(saved);
        }
        notificationClient.notifyRequestCreated(saved);
        return requestMapper.toResponse(saved, slots);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RequestResponseDTO> findAll(Long clientId, RequestStatus status, CurrentActor actor) {
        List<ServiceRequest> requests = switch (actor.role()) {
            case CLIENT -> {
                if (clientId != null && !clientId.equals(actor.userId())) {
                    throw new ForbiddenOperationException("Solo puedes consultar tus propias solicitudes.");
                }
                yield status == null
                        ? serviceRequestRepository.findByClientIdOrderByCreatedAtDesc(actor.userId())
                        : serviceRequestRepository.findByClientIdAndStatusOrderByCreatedAtDesc(actor.userId(), status);
            }
            case PROVIDER -> {
                if (clientId != null) {
                    throw new ForbiddenOperationException("Solo puedes consultar las solicitudes que tienes asignadas.");
                }
                yield status == null
                        ? serviceRequestRepository.findByProviderIdOrderByCreatedAtDesc(actor.userId())
                        : serviceRequestRepository.findByProviderIdAndStatusOrderByCreatedAtDesc(actor.userId(), status);
            }
            case ADMIN -> findAllForAdmin(clientId, status);
            default -> throw new ForbiddenOperationException("No tienes permiso para consultar solicitudes.");
        };
        return toResponses(requests);
    }

    @Override
    @Transactional(readOnly = true)
    public RequestResponseDTO findById(Long id, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        if (!isParticipant(request, actor)) {
            throw new ForbiddenOperationException("No tienes permiso para consultar esta solicitud.");
        }
        return toResponse(request);
    }

    @Override
    @Transactional
    public RequestResponseDTO update(Long id, UpdateRequestDTO dto, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        requireOwner(request, actor);

        // RF3.3: solo antes de que sea aceptada
        if (!request.getStatus().isEditable()) {
            throw new BusinessRuleException("REQUEST_NOT_EDITABLE",
                    "La solicitud ya no se puede modificar porque está " + request.getStatus().label() + ".");
        }
        validateLocation(request.getMode(), dto.getAddress(), dto.getLatitude(), dto.getLongitude(), dto.getZoneId());
        if (request.getMode() == RequestMode.SCHEDULED) {
            validateSlots(dto.getDateSlots());
        }

        requestMapper.applyUpdate(request, dto);
        ServiceTypeInfo serviceType = catalogClient.findServiceType(request.getServiceTypeId())
                .orElseThrow(() -> new InvalidRequestDataException("serviceTypeId", "El subservicio no existe."));
        policies.forEach(policy -> policy.validate(request, serviceType));
        ServiceRequest saved = serviceRequestRepository.save(request);
        if (saved.getMode() == RequestMode.SCHEDULED) {
            // RF3.3: las cotizaciones recibidas quedan obsoletas; el profesional debe cotizar de nuevo
            quoteRepository.changeStatus(saved.getId(), QuoteStatus.OPEN, QuoteStatus.OUTDATED, null);
            slotRepository.deleteByRequestId(saved.getId());
            slotRepository.saveAll(requestMapper.toSlots(saved.getId(), dto.getDateSlots()));
        }
        journal.activity(saved.getId(), actor, "REQUEST_UPDATED", "requests");
        return toResponse(saved);
    }

    @Override
    @Transactional
    public RequestResponseDTO cancel(Long id, CancelRequestDTO dto, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        if (!actor.is(ActorRole.SERVICE) && !isParticipant(request, actor)) {
            throw new ForbiddenOperationException("No tienes permiso para cancelar esta solicitud.");
        }

        // RF3.4: el cliente y el profesional solo antes de que el servicio esté en curso; el administrador y el sistema siempre
        RequestStatus previous = request.getStatus();
        transitionPolicy.check(previous, RequestStatus.CANCELLED, actor.role());

        request.setStatus(RequestStatus.CANCELLED);
        request.setCancellationReason(dto.getReason().trim());
        request.setCancelledAt(Instant.now(clock));

        ServiceRequest saved = serviceRequestRepository.save(request);
        journal.statusChanged(saved, previous, actor, saved.getCancellationReason());
        if (previous == RequestStatus.ON_THE_WAY) {
            tracking(() -> dispatchClient.endTracking(saved.getId()), saved.getId());
        }
        if (saved.getMode() == RequestMode.URGENT && previous == RequestStatus.PENDING) {
            withdrawOffers(saved.getId());
        }
        if (saved.getMode() == RequestMode.SCHEDULED && previous == RequestStatus.OPEN) {
            // RF3.4: retira las cotizaciones abiertas
            quoteRepository.changeStatus(saved.getId(), QuoteStatus.OPEN, QuoteStatus.REJECTED, null);
        }
        notificationClient.notifyStatusChanged(saved);
        return toResponse(saved);
    }

    @Override
    @Transactional
    public RequestResponseDTO changeStatus(Long id, ChangeStatusDTO dto, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        RequestStatus from = request.getStatus();
        RequestStatus target = dto.getStatus();

        if (target == RequestStatus.CANCELLED) {
            throw new BusinessRuleException("USE_CANCEL_ENDPOINT",
                    "Para cancelar usa PATCH /api/v1/requests/{id}/cancel con el motivo.");
        }
        if (from == RequestStatus.OPEN && target == RequestStatus.ACCEPTED) {
            throw new BusinessRuleException("USE_QUOTE_ACCEPTANCE",
                    "Una solicitud programada se acepta aceptando una de sus cotizaciones.");
        }
        if (from == RequestStatus.PENDING && target == RequestStatus.OPEN) {
            throw new BusinessRuleException("USE_CONVERT_ENDPOINT",
                    "Para convertir una urgencia en programada usa PATCH /api/v1/requests/{id}/convert con dirección, "
                            + "zona y franjas.");
        }
        transitionPolicy.check(from, target, actor.role());

        if (from == RequestStatus.PENDING && target == RequestStatus.ACCEPTED) {
            // RF3.5: acepta el profesional de la oferta, o el sistema (dispatch) indica a quién asignó
            Long providerId = actor.is(ActorRole.PROVIDER) ? actor.userId() : dto.getProviderId();
            if (providerId == null) {
                throw new InvalidRequestDataException("providerId", "Indica el profesional asignado.");
            }
            request.setProviderId(providerId);
        } else if (actor.is(ActorRole.PROVIDER) && !actor.userId().equals(request.getProviderId())) {
            throw new ForbiddenOperationException("Solo el profesional asignado puede cambiar el estado de esta solicitud.");
        }

        request.setStatus(target);
        ServiceRequest saved = serviceRequestRepository.save(request);
        journal.statusChanged(saved, from, actor, null);
        if (target == RequestStatus.ON_THE_WAY) {
            tracking(() -> dispatchClient.startTracking(saved), saved.getId());
        } else if (from == RequestStatus.ON_THE_WAY) {
            tracking(() -> dispatchClient.endTracking(saved.getId()), saved.getId());
        }
        notificationClient.notifyStatusChanged(saved);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public RequestResponseDTO markUnanswered(Long id, CurrentActor actor) {
        requireRole(actor, ActorRole.SERVICE);
        ServiceRequest request = getOrThrow(id);
        if (request.getMode() != RequestMode.URGENT || request.getStatus() != RequestStatus.PENDING) {
            // Cancelada, convertida o ya asignada: el aviso ya no aplica
            throw new BusinessRuleException("REQUEST_NOT_WAITING",
                    "La solicitud " + id + " no es una urgencia esperando profesional.");
        }
        notificationClient.notifyUrgentUnanswered(request);
        return toResponse(request);
    }

    @Override
    @Transactional(readOnly = true)
    public List<RequestResponseDTO> findAll(Long clientId, RequestStatus status, Long serviceTypeId,
                                            LocalDate from, LocalDate to, CurrentActor actor) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new InvalidRequestDataException("to", "La fecha final no puede ser anterior a la inicial.");
        }
        List<RequestResponseDTO> all = findAll(clientId, status, actor);
        Instant start = from == null ? null : from.atStartOfDay(COLOMBIA).toInstant();
        Instant end = to == null ? null : to.plusDays(1).atStartOfDay(COLOMBIA).toInstant();
        return all.stream()
                .filter(r -> serviceTypeId == null || serviceTypeId.equals(r.getServiceTypeId()))
                .filter(r -> start == null || !r.getCreatedAt().isBefore(start))
                .filter(r -> end == null || r.getCreatedAt().isBefore(end))
                .toList();
    }

    @Override
    @Transactional
    public RequestResponseDTO convertToScheduled(Long id, ConvertRequestDTO dto, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        requireOwner(request, actor);
        if (request.getMode() != RequestMode.URGENT || request.getStatus() != RequestStatus.PENDING) {
            throw new BusinessRuleException("REQUEST_NOT_CONVERTIBLE",
                    "Solo se convierte una urgencia que todavía espera profesional.");
        }
        transitionPolicy.check(RequestStatus.PENDING, RequestStatus.OPEN, actor.role());
        validateLocation(RequestMode.SCHEDULED, dto.address(), request.getLatitude(), request.getLongitude(), dto.zoneId());
        validateSlots(dto.dateSlots());

        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        request.setAddress(dto.address().trim());
        request.setZoneId(dto.zoneId());
        // RF3.8: en una programada el valor acordado sale de la cotización aceptada
        request.setAgreedValue(null);
        ServiceRequest saved = serviceRequestRepository.save(request);
        slotRepository.saveAll(requestMapper.toSlots(saved.getId(), dto.dateSlots()));
        journal.statusChanged(saved, RequestStatus.PENDING, actor, "Convertida de urgente a programada (RF3.6).");

        withdrawOffers(saved.getId());
        notifyCandidateProviders(saved);
        notificationClient.notifyStatusChanged(saved);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StatusChangeDTO> findHistory(Long id, CurrentActor actor) {
        ServiceRequest request = getOrThrow(id);
        if (!actor.is(ActorRole.SERVICE) && !isParticipant(request, actor)) {
            throw new ForbiddenOperationException("No tienes permiso para consultar esta solicitud.");
        }
        return statusHistory.findByRequestIdOrderByChangedAtAscIdAsc(id).stream().map(StatusChangeDTO::from).toList();
    }

    private RequestResponseDTO toResponse(ServiceRequest request) {
        return requestMapper.toResponse(request, slotRepository.findByRequestIdOrderByStartsAtAsc(request.getId()));
    }

    /** Carga las franjas de todas las solicitudes con una sola consulta. */
    private List<RequestResponseDTO> toResponses(List<ServiceRequest> requests) {
        if (requests.isEmpty()) {
            return List.of();
        }
        Map<Long, List<RequestDateSlot>> slotsByRequest = slotRepository
                .findByRequestIdInOrderByStartsAtAsc(requests.stream().map(ServiceRequest::getId).toList())
                .stream().collect(Collectors.groupingBy(RequestDateSlot::getRequestId));
        return requests.stream()
                .map(request -> requestMapper.toResponse(request, slotsByRequest.getOrDefault(request.getId(), List.of())))
                .toList();
    }

    /** RN-02: avisa a los profesionales candidatos. Si el directorio no responde, la solicitud se crea igual (RNF-12). */
    private void notifyCandidateProviders(ServiceRequest request) {
        try {
            List<Long> providers = providerDirectory.findProvidersFor(request.getServiceTypeId(), request.getZoneId());
            if (!providers.isEmpty()) {
                notificationClient.notifyProviders(request, providers);
            }
        } catch (DependencyUnavailableException ex) {
            log.warn("No se pudo avisar a los profesionales de la solicitud {}: {}", request.getId(), ex.getMessage());
        }
    }

    /**
     * RNF-14: si dispatch no responde, el cambio de estado se hace igual; el cliente ve "en camino" sin mapa.
     */
    private void tracking(Runnable call, Long requestId) {
        try {
            call.run();
        } catch (DependencyUnavailableException ex) {
            log.warn("No se pudo actualizar el seguimiento de la solicitud {}: {}", requestId, ex.getMessage());
        }
    }

    /** Cancelar no depende de dispatch: si no responde se registra y la solicitud igual se cancela (RNF-12). */
    private void withdrawOffers(Long requestId) {
        try {
            dispatchClient.withdrawOffers(requestId);
        } catch (DependencyUnavailableException ex) {
            log.warn("No se pudieron retirar las ofertas de la solicitud {}: {}", requestId, ex.getMessage());
        }
    }

    private List<ServiceRequest> findAllForAdmin(Long clientId, RequestStatus status) {
        if (clientId != null && status != null) {
            return serviceRequestRepository.findByClientIdAndStatusOrderByCreatedAtDesc(clientId, status);
        }
        if (clientId != null) {
            return serviceRequestRepository.findByClientIdOrderByCreatedAtDesc(clientId);
        }
        if (status != null) {
            return serviceRequestRepository.findByStatusOrderByCreatedAtDesc(status);
        }
        return serviceRequestRepository.findAllByOrderByCreatedAtDesc();
    }

    private void requireRole(CurrentActor actor, ActorRole role) {
        if (!actor.is(role)) {
            throw new ForbiddenOperationException("Tu rol no tiene permiso para realizar esta operación.");
        }
    }

    /** El cliente dueño de la solicitud; ni el administrador ni el profesional editan a nombre del cliente. */
    private void requireOwner(ServiceRequest request, CurrentActor actor) {
        requireRole(actor, ActorRole.CLIENT);
        if (!request.getClientId().equals(actor.userId())) {
            throw new ForbiddenOperationException("La solicitud no te pertenece.");
        }
    }

    /** Dueño, profesional asignado o administrador. */
    private boolean isParticipant(ServiceRequest request, CurrentActor actor) {
        return switch (actor.role()) {
            case ADMIN -> true;
            case CLIENT -> request.getClientId().equals(actor.userId());
            case PROVIDER -> actor.userId().equals(request.getProviderId());
            default -> false;
        };
    }

    private ServiceRequest getOrThrow(Long id) {
        return serviceRequestRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("La solicitud " + id + " no existe."));
    }

    /**
     * RF3.1: una urgencia necesita ubicación puntual (latitud y longitud).
     * RF3.2: una programada necesita dirección y zona.
     * En cualquier modo, latitud y longitud van juntas.
     */
    private void validateLocation(RequestMode mode, String address, BigDecimal latitude, BigDecimal longitude,
                                  Long zoneId) {
        if ((latitude == null) != (longitude == null)) {
            throw new InvalidRequestDataException(latitude == null ? "latitude" : "longitude",
                    "La latitud y la longitud deben enviarse juntas.");
        }
        if (mode == RequestMode.URGENT && latitude == null) {
            throw new InvalidRequestDataException("latitude",
                    "Una solicitud urgente necesita la ubicación (latitud y longitud).");
        }
        if (mode == RequestMode.SCHEDULED && (address == null || address.isBlank())) {
            throw new InvalidRequestDataException("address", "Una solicitud programada necesita la dirección.");
        }
        if (mode == RequestMode.SCHEDULED && zoneId == null) {
            throw new InvalidRequestDataException("zoneId", "Una solicitud programada necesita la zona.");
        }
    }

    /** RF3.2: una programada ofrece al menos una franja futura y cada franja termina después de empezar. */
    private void validateSlots(List<DateSlotDTO> slots) {
        if (slots == null || slots.isEmpty()) {
            throw new InvalidRequestDataException("dateSlots",
                    "Una solicitud programada necesita al menos una franja horaria.");
        }
        Instant now = Instant.now(clock);
        boolean anyFuture = false;
        for (DateSlotDTO slot : slots) {
            if (!slot.getEndsAt().isAfter(slot.getStartsAt())) {
                throw new InvalidRequestDataException("dateSlots", "Cada franja debe terminar después de empezar.");
            }
            anyFuture |= slot.getStartsAt().isAfter(now);
        }
        if (!anyFuture) {
            throw new InvalidRequestDataException("dateSlots", "Al menos una franja debe ser futura.");
        }
    }
}