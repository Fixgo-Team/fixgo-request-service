package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import co.fixgo.request.dto.UpdateRequestDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.DependencyUnavailableException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.InvalidRequestDataException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.exceptions.ZoneNotResolvedException;
import co.fixgo.request.mappers.RequestMapper;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDateSlot;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.policies.RequestTransitionPolicy;
import co.fixgo.request.policies.VehicleDataPolicy;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.RequestDateSlotRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.services.RequestJournal;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.dto.StatusChangeDTO;
import java.time.LocalDate;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

/**
 * Pruebas unitarias de las reglas de negocio, con dobles de las interfaces (sin base de datos ni Spring).
 */
class RequestServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-12T01:30:00Z");

    private static final CurrentActor CLIENT = new CurrentActor(55L, ActorRole.CLIENT);
    private static final CurrentActor OTHER_CLIENT = new CurrentActor(56L, ActorRole.CLIENT);
    private static final CurrentActor PROVIDER = new CurrentActor(77L, ActorRole.PROVIDER);
    private static final CurrentActor ADMIN = new CurrentActor(1L, ActorRole.ADMIN);
    private static final CurrentActor SERVICE = new CurrentActor(9L, ActorRole.SERVICE);

    private final Long serviceTypeId = 7L;
    private final AtomicLong ids = new AtomicLong(100);

    private ServiceRequestRepository repository;
    private RequestDateSlotRepository slotRepository;
    private QuoteRepository quoteRepository;
    private CatalogClient catalogClient;
    private NotificationClient notificationClient;
    private DispatchClient dispatchClient;
    private RequestJournal journal;
    private StatusChangeRepository statusHistory;
    private ProviderDirectory providerDirectory;
    private RequestServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(ServiceRequestRepository.class);
        catalogClient = mock(CatalogClient.class);
        notificationClient = mock(NotificationClient.class);
        slotRepository = mock(RequestDateSlotRepository.class);
        quoteRepository = mock(QuoteRepository.class);
        dispatchClient = mock(DispatchClient.class);
        providerDirectory = mock(ProviderDirectory.class);
        journal = mock(RequestJournal.class);
        statusHistory = mock(StatusChangeRepository.class);
        service = new RequestServiceImpl(repository, slotRepository, quoteRepository, new RequestMapper(), catalogClient,
                notificationClient, dispatchClient, providerDirectory, new RequestTransitionPolicy(),
                List.of(new VehicleDataPolicy()), journal, statusHistory, Clock.fixed(NOW, ZoneOffset.UTC));
        when(slotRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(serviceType(true, true)));
        when(repository.save(any(ServiceRequest.class))).thenAnswer(invocation -> {
            ServiceRequest saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(ids.incrementAndGet());
            }
            return saved;
        });
    }

    @Test
    void urgentRequestStartsPendingAndNotifies() {
        RequestResponseDTO result = service.create(urgentDto(), CLIENT);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(result.getVehiclePlate()).isEqualTo("ABC123");
        verify(notificationClient).notifyRequestCreated(any(ServiceRequest.class));
    }

    @Test
    void urgentRequestStoresReferencePriceAsAgreedValue() {
        RequestResponseDTO result = service.create(urgentDto(), CLIENT);

        assertThat(result.getAgreedValue()).isEqualByComparingTo("85000.00");
    }

    @Test
    void scheduledRequestStartsOpenWithoutAgreedValue() {
        RequestResponseDTO result = service.create(scheduledDto(), CLIENT);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.OPEN);
        assertThat(result.getZoneId()).isEqualTo(3L);
        assertThat(result.getAgreedValue()).isNull();
    }

    @Test
    void urgentRequestWithoutLocationIsRejected() {
        CreateRequestDTO dto = urgentDto();
        dto.setLatitude(null);
        dto.setLongitude(null);

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void scheduledRequestWithoutAddressIsRejected() {
        CreateRequestDTO dto = scheduledDto();
        dto.setAddress("  ");

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void scheduledRequestWithoutZoneIsRejected() {
        CreateRequestDTO dto = scheduledDto();
        dto.setZoneId(null);

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("zoneId"));
        verify(repository, never()).save(any());
    }

    @Test
    void urgentRequestDoesNotNeedZone() {
        CreateRequestDTO dto = urgentDto();
        dto.setZoneId(null);

        assertThat(service.create(dto, CLIENT).getStatus()).isEqualTo(RequestStatus.PENDING);
    }

    @Test
    void urgentModeIsRejectedWhenServiceTypeDoesNotAllowIt() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(serviceType(true, false)));

        assertThatThrownBy(() -> service.create(urgentDto(), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("URGENT_MODE_NOT_ALLOWED");
    }

    @Test
    void inactiveServiceTypeIsRejected() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(serviceType(false, true)));

        assertThatThrownBy(() -> service.create(urgentDto(), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("SERVICE_TYPE_INACTIVE");
    }

    @Test
    void unknownServiceTypeIsRejected() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(urgentDto(), CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void acceptedRequestCannotBeUpdated() {
        ServiceRequest existing = existing(RequestStatus.ACCEPTED);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Nueva descripción");
        dto.setLatitude(new BigDecimal("2.927300"));
        dto.setLongitude(new BigDecimal("-75.281900"));

        assertThatThrownBy(() -> service.update(existing.getId(), dto, CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_EDITABLE");
    }

    @Test
    void openRequestIsUpdated() {
        ServiceRequest existing = existing(RequestStatus.PENDING);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("  Ahora tampoco prende el radio ");
        dto.setLatitude(new BigDecimal("2.930000"));
        dto.setLongitude(new BigDecimal("-75.280000"));
        dto.setVehiclePlate("xyz12d");

        RequestResponseDTO result = service.update(existing.getId(), dto, CLIENT);

        assertThat(result.getDescription()).isEqualTo("Ahora tampoco prende el radio");
        assertThat(result.getVehiclePlate()).isEqualTo("XYZ12D");
    }

    @Test
    void updateWithOnlyLatitudeIsRejected() {
        ServiceRequest existing = existing(RequestStatus.PENDING);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Nueva descripción");
        dto.setLatitude(new BigDecimal("2.930000"));

        assertThatThrownBy(() -> service.update(existing.getId(), dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void openRequestIsCancelledWithReason() {
        ServiceRequest existing = existing(RequestStatus.OPEN);

        RequestResponseDTO result = service.cancel(existing.getId(), new CancelRequestDTO("Ya lo solucioné"), CLIENT);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.CANCELLED);
        assertThat(result.getCancellationReason()).isEqualTo("Ya lo solucioné");
        assertThat(result.getCancelledAt()).isEqualTo(NOW);
        verify(notificationClient).notifyStatusChanged(existing);
    }

    @Test
    void findByIdReturnsTheRequest() {
        ServiceRequest existing = existing(RequestStatus.PENDING);

        assertThat(service.findById(existing.getId(), CLIENT).getId()).isEqualTo(existing.getId());
    }

    @Test
    void createTakesTheClientFromTheActor() {
        CreateRequestDTO dto = scheduledDto();

        service.create(dto, CLIENT);

        ArgumentCaptor<ServiceRequest> captor = ArgumentCaptor.forClass(ServiceRequest.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getClientId()).isEqualTo(55L);
    }

    @ParameterizedTest
    @EnumSource(value = ActorRole.class, names = {"PROVIDER", "ADMIN", "SERVICE"})
    void onlyClientsCanCreate(ActorRole role) {
        assertThatThrownBy(() -> service.create(urgentDto(), new CurrentActor(9L, role)))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void clientListsOnlyOwnRequests() {
        ServiceRequest open = existing(RequestStatus.OPEN);
        when(repository.findByClientIdOrderByCreatedAtDesc(55L)).thenReturn(List.of(open));
        when(repository.findByClientIdAndStatusOrderByCreatedAtDesc(55L, RequestStatus.OPEN))
                .thenReturn(List.of(open));

        assertThat(service.findAll(null, null, CLIENT)).hasSize(1);
        assertThat(service.findAll(55L, RequestStatus.OPEN, CLIENT)).hasSize(1);
    }

    @Test
    void clientCannotListAnotherClientsRequests() {
        assertThatThrownBy(() -> service.findAll(56L, null, CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void providerListsOnlyAssignedRequests() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        when(repository.findByProviderIdOrderByCreatedAtDesc(77L)).thenReturn(List.of(accepted));
        when(repository.findByProviderIdAndStatusOrderByCreatedAtDesc(77L, RequestStatus.ACCEPTED))
                .thenReturn(List.of(accepted));

        assertThat(service.findAll(null, null, PROVIDER)).hasSize(1);
        assertThat(service.findAll(null, RequestStatus.ACCEPTED, PROVIDER)).hasSize(1);
        assertThatThrownBy(() -> service.findAll(55L, null, PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void adminListsEverythingWithOptionalFilters() {
        ServiceRequest open = existing(RequestStatus.OPEN);
        ServiceRequest pending = existing(RequestStatus.PENDING);
        when(repository.findByClientIdAndStatusOrderByCreatedAtDesc(55L, RequestStatus.OPEN))
                .thenReturn(List.of(open));
        when(repository.findByClientIdOrderByCreatedAtDesc(55L)).thenReturn(List.of(open, pending));
        when(repository.findByStatusOrderByCreatedAtDesc(RequestStatus.PENDING)).thenReturn(List.of(pending));
        when(repository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of());

        assertThat(service.findAll(55L, RequestStatus.OPEN, ADMIN)).hasSize(1);
        assertThat(service.findAll(55L, null, ADMIN)).hasSize(2);
        assertThat(service.findAll(null, RequestStatus.PENDING, ADMIN)).hasSize(1);
        assertThat(service.findAll(null, null, ADMIN)).isEmpty();
    }

    @Test
    void internalServicesCannotListRequests() {
        assertThatThrownBy(() -> service.findAll(null, null, SERVICE))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void ownerAssignedProviderAndAdminCanReadARequest() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        assertThat(service.findById(accepted.getId(), CLIENT)).isNotNull();
        assertThat(service.findById(accepted.getId(), PROVIDER)).isNotNull();
        assertThat(service.findById(accepted.getId(), ADMIN)).isNotNull();
    }

    @Test
    void strangersCannotReadARequest() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        assertThatThrownBy(() -> service.findById(accepted.getId(), OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.findById(accepted.getId(), new CurrentActor(78L, ActorRole.PROVIDER)))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.findById(accepted.getId(), SERVICE))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void onlyTheOwnerClientCanUpdate() {
        ServiceRequest existing = existing(RequestStatus.PENDING);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Nueva descripción");
        dto.setLatitude(new BigDecimal("2.930000"));
        dto.setLongitude(new BigDecimal("-75.280000"));

        assertThatThrownBy(() -> service.update(existing.getId(), dto, OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.update(existing.getId(), dto, ADMIN))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.update(existing.getId(), dto, PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(repository, never()).save(existing);
    }

    @Test
    void vehicleDataIsRequiredWhenTheServiceTypeAsksForIt() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(vehicleServiceType()));
        CreateRequestDTO dto = urgentDto();
        dto.setVehiclePlate(null);

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VEHICLE_DATA_REQUIRED"));
        verify(repository, never()).save(any());
    }

    @Test
    void vehicleDataIsAcceptedWhenComplete() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(vehicleServiceType()));
        CreateRequestDTO dto = urgentDto();
        dto.setVehicleBrand("Chevrolet");
        dto.setVehicleType("Automóvil");

        assertThat(service.create(dto, CLIENT).getStatus()).isEqualTo(RequestStatus.PENDING);
    }

    @Test
    void updateKeepsRequiringVehicleData() {
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.of(vehicleServiceType()));
        ServiceRequest existing = existing(RequestStatus.PENDING);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Nueva descripción");
        dto.setLatitude(new BigDecimal("2.930000"));
        dto.setLongitude(new BigDecimal("-75.280000"));

        assertThatThrownBy(() -> service.update(existing.getId(), dto, CLIENT))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VEHICLE_DATA_REQUIRED"));
        verify(repository, never()).save(existing);
    }

    @Test
    void updateFailsWhenTheServiceTypeNoLongerExists() {
        ServiceRequest existing = existing(RequestStatus.PENDING);
        when(catalogClient.findServiceType(serviceTypeId)).thenReturn(Optional.empty());
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Nueva descripción");
        dto.setLatitude(new BigDecimal("2.930000"));
        dto.setLongitude(new BigDecimal("-75.280000"));

        assertThatThrownBy(() -> service.update(existing.getId(), dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @ParameterizedTest
    @EnumSource(value = RequestStatus.class, names = {"PENDING", "OPEN", "ACCEPTED", "ON_THE_WAY"})
    void clientCancelsBeforeTheServiceIsInProgress(RequestStatus status) {
        ServiceRequest existing = existing(status);

        assertThat(service.cancel(existing.getId(), new CancelRequestDTO("Cambio de planes"), CLIENT).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
    }

    @ParameterizedTest
    @EnumSource(value = RequestStatus.class, names = {"IN_PROGRESS", "COMPLETED", "CANCELLED", "EXPIRED"})
    void clientCannotCancelFromTheseStates(RequestStatus status) {
        ServiceRequest existing = existing(status);

        assertThatThrownBy(() -> service.cancel(existing.getId(), new CancelRequestDTO("Cambio de planes"), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_CANCELLABLE");
        verify(repository, never()).save(existing);
    }

    @Test
    void assignedProviderCancelsOnlyWhileAcceptedOrOnTheWay() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);
        ServiceRequest inProgress = existing(RequestStatus.IN_PROGRESS);
        inProgress.setProviderId(77L);

        assertThat(service.cancel(accepted.getId(), new CancelRequestDTO("Imprevisto"), PROVIDER).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
        assertThatThrownBy(() -> service.cancel(inProgress.getId(), new CancelRequestDTO("Imprevisto"), PROVIDER))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_CANCELLABLE");
    }

    @Test
    void adminAndSystemCancelEvenWhileInProgress() {
        ServiceRequest first = existing(RequestStatus.IN_PROGRESS);
        ServiceRequest second = existing(RequestStatus.IN_PROGRESS);

        assertThat(service.cancel(first.getId(), new CancelRequestDTO("Suspensión de la cuenta"), ADMIN).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
        assertThat(service.cancel(second.getId(), new CancelRequestDTO("Verificación revocada"), SERVICE).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
    }

    @Test
    void finalRequestsCannotBeCancelledEvenByAdmin() {
        ServiceRequest completed = existing(RequestStatus.COMPLETED);

        assertThatThrownBy(() -> service.cancel(completed.getId(), new CancelRequestDTO("Error"), ADMIN))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_CANCELLABLE");
    }

    @Test
    void providerThatIsNotAssignedCannotCancel() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(78L);

        assertThatThrownBy(() -> service.cancel(accepted.getId(), new CancelRequestDTO("Imprevisto"), PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void strangersCannotCancel() {
        ServiceRequest existing = existing(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.cancel(existing.getId(), new CancelRequestDTO("Motivo"), OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(repository, never()).save(existing);
    }

    @Test
    void adminCanCancel() {
        ServiceRequest existing = existing(RequestStatus.OPEN);

        assertThat(service.cancel(existing.getId(), new CancelRequestDTO("Cuenta suspendida"), ADMIN).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
    }
    @Test
    void unknownRequestReturnsNotFound() {
        Long id = 999L;
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(id, CLIENT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // Fase 4: franjas (RF3.2), emparejamiento de urgencias (RF3.5) y aviso a profesionales (RN-02)
    // ---------------------------------------------------------------------------------------------

    @Test
    void urgentRequestAsksDispatchForMatching() {
        service.create(urgentDto(), CLIENT);

        verify(dispatchClient).requestMatching(any(ServiceRequest.class));
        verify(providerDirectory, never()).findProvidersFor(any(), any());
        verify(slotRepository, never()).saveAll(anyList());
    }

    @Test
    void urgentRequestIsNotCreatedWhenDispatchIsUnavailable() {
        doThrow(new DependencyUnavailableException("dispatch-matchmaking", "Intenta de nuevo."))
                .when(dispatchClient).requestMatching(any(ServiceRequest.class));

        assertThatThrownBy(() -> service.create(urgentDto(), CLIENT))
                .isInstanceOf(DependencyUnavailableException.class);
        verify(notificationClient, never()).notifyRequestCreated(any());
    }

    @Test
    void urgentRequestFailsWhenDispatchCannotResolveTheZone() {
        doThrow(new ZoneNotResolvedException()).when(dispatchClient).requestMatching(any(ServiceRequest.class));

        assertThatThrownBy(() -> service.create(urgentDto(), CLIENT))
                .isInstanceOfSatisfying(ZoneNotResolvedException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("ZONE_NOT_RESOLVED"));
    }

    @Test
    void scheduledRequestStoresSlotsAndNotifiesCandidateProviders() {
        when(providerDirectory.findProvidersFor(serviceTypeId, 3L)).thenReturn(List.of(201L, 202L));

        RequestResponseDTO result = service.create(scheduledDto(), CLIENT);

        assertThat(result.getDateSlots()).hasSize(1);
        verify(slotRepository).saveAll(anyList());
        verify(notificationClient).notifyProviders(any(ServiceRequest.class), org.mockito.ArgumentMatchers.eq(List.of(201L, 202L)));
        verify(dispatchClient, never()).requestMatching(any());
    }

    @Test
    void scheduledRequestWithoutCandidatesDoesNotNotifyProviders() {
        when(providerDirectory.findProvidersFor(serviceTypeId, 3L)).thenReturn(List.of());

        service.create(scheduledDto(), CLIENT);

        verify(notificationClient, never()).notifyProviders(any(), anyList());
    }

    @Test
    void scheduledRequestIsCreatedEvenIfTheProviderDirectoryIsDown() {
        when(providerDirectory.findProvidersFor(serviceTypeId, 3L))
                .thenThrow(new DependencyUnavailableException("provider-service", "No responde."));

        RequestResponseDTO result = service.create(scheduledDto(), CLIENT);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.OPEN);
        verify(notificationClient).notifyRequestCreated(any(ServiceRequest.class));
    }

    @Test
    void scheduledRequestWithoutSlotsIsRejected() {
        CreateRequestDTO dto = scheduledDto();
        dto.setDateSlots(List.of());

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("dateSlots"));
        verify(repository, never()).save(any());
    }

    @Test
    void slotThatEndsBeforeItStartsIsRejected() {
        CreateRequestDTO dto = scheduledDto();
        dto.setDateSlots(List.of(new DateSlotDTO(NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofHours(20)))));

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void slotsThatAreAllInThePastAreRejected() {
        CreateRequestDTO dto = scheduledDto();
        dto.setDateSlots(List.of(new DateSlotDTO(NOW.minus(Duration.ofDays(2)), NOW.minus(Duration.ofDays(1)))));

        assertThatThrownBy(() -> service.create(dto, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void updatingAScheduledRequestReplacesItsSlots() {
        ServiceRequest existing = existingScheduled(RequestStatus.OPEN);
        UpdateRequestDTO dto = new UpdateRequestDTO();
        dto.setDescription("Ahora también hace ruido");
        dto.setAddress("Calle 11 # 6-30, Neiva");
        dto.setZoneId(3L);
        dto.setDateSlots(List.of(slot(Duration.ofDays(2), Duration.ofHours(2))));

        service.update(existing.getId(), dto, CLIENT);

        verify(slotRepository).deleteByRequestId(existing.getId());
        verify(slotRepository).saveAll(anyList());
        // RF3.3: las cotizaciones recibidas quedan obsoletas
        verify(quoteRepository).changeStatus(existing.getId(), QuoteStatus.OPEN, QuoteStatus.OUTDATED, null);
    }

    @Test
    void cancellingAnOpenScheduledRequestRejectsItsOpenQuotes() {
        ServiceRequest open = existingScheduled(RequestStatus.OPEN);

        service.cancel(open.getId(), new CancelRequestDTO("Ya no lo necesito"), CLIENT);

        verify(quoteRepository).changeStatus(open.getId(), QuoteStatus.OPEN, QuoteStatus.REJECTED, null);
        verify(dispatchClient, never()).withdrawOffers(any());
    }

    @Test
    void cancellingAPendingUrgentRequestWithdrawsItsOffers() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        service.cancel(pending.getId(), new CancelRequestDTO("Ya no lo necesito"), CLIENT);

        verify(dispatchClient).withdrawOffers(pending.getId());
    }

    @Test
    void cancellationSucceedsEvenIfDispatchCannotWithdrawTheOffers() {
        ServiceRequest pending = existing(RequestStatus.PENDING);
        doThrow(new DependencyUnavailableException("dispatch-matchmaking", "No responde."))
                .when(dispatchClient).withdrawOffers(pending.getId());

        assertThat(service.cancel(pending.getId(), new CancelRequestDTO("Ya no lo necesito"), CLIENT).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
    }

    @Test
    void cancellingAnAcceptedRequestDoesNotCallDispatch() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);

        service.cancel(accepted.getId(), new CancelRequestDTO("Cambio de planes"), CLIENT);

        verify(dispatchClient, never()).withdrawOffers(any());
    }

    @Test
    void listingReturnsTheSlotsOfEachRequest() {
        ServiceRequest scheduled = existingScheduled(RequestStatus.OPEN);
        RequestDateSlot slot = new RequestDateSlot();
        slot.setRequestId(scheduled.getId());
        slot.setStartsAt(NOW.plus(Duration.ofDays(1)));
        slot.setEndsAt(NOW.plus(Duration.ofDays(1)).plus(Duration.ofHours(2)));
        when(repository.findByClientIdOrderByCreatedAtDesc(55L)).thenReturn(List.of(scheduled));
        when(slotRepository.findByRequestIdInOrderByStartsAtAsc(List.of(scheduled.getId()))).thenReturn(List.of(slot));

        List<RequestResponseDTO> result = service.findAll(null, null, CLIENT);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getDateSlots()).hasSize(1);
    }

    // ---------------------------------------------------------------------------------------------
    // Cambio de estado (RF4.2, tabla 26)
    // ---------------------------------------------------------------------------------------------

    @Test
    void providerAcceptsAPendingUrgentRequestAndIsAssigned() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        RequestResponseDTO result = service.changeStatus(pending.getId(),
                new ChangeStatusDTO(RequestStatus.ACCEPTED, null), PROVIDER);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.ACCEPTED);
        assertThat(result.getProviderId()).isEqualTo(77L);
        verify(notificationClient).notifyStatusChanged(pending);
    }

    @Test
    void systemAssignsTheProviderChosenByDispatch() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        RequestResponseDTO result = service.changeStatus(pending.getId(),
                new ChangeStatusDTO(RequestStatus.ACCEPTED, 201L), SERVICE);

        assertThat(result.getProviderId()).isEqualTo(201L);
    }

    // ---------- RF4.5 y RN-08: historial ----------

    @Test
    void everyStatusChangeGoesToTheJournal() {
        RequestResponseDTO created = service.create(urgentDto(), CLIENT);
        verify(journal).statusChanged(any(ServiceRequest.class), org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.eq(CLIENT),
                org.mockito.ArgumentMatchers.isNull());

        ServiceRequest pending = existing(RequestStatus.PENDING);
        service.changeStatus(pending.getId(), new ChangeStatusDTO(RequestStatus.ACCEPTED, 201L), SERVICE);
        verify(journal).statusChanged(pending, RequestStatus.PENDING, SERVICE, null);

        ServiceRequest toCancel = existing(RequestStatus.PENDING);
        service.cancel(toCancel.getId(), new CancelRequestDTO("  Ya no lo necesito  "), CLIENT);
        verify(journal).statusChanged(toCancel, RequestStatus.PENDING, CLIENT, "Ya no lo necesito");
        assertThat(created.getStatus()).isEqualTo(RequestStatus.PENDING);
    }

    @Test
    void participantsAndTheSystemReadTheHistory() {
        ServiceRequest request = existing(RequestStatus.ACCEPTED);
        when(statusHistory.findByRequestIdOrderByChangedAtAscIdAsc(request.getId())).thenReturn(List.of(
                new StatusChange(request.getId(), null, RequestStatus.PENDING, 55L, ActorRole.CLIENT, null, NOW),
                new StatusChange(request.getId(), RequestStatus.PENDING, RequestStatus.ACCEPTED, 9L, ActorRole.SERVICE,
                        null, NOW.plusSeconds(60))));

        List<StatusChangeDTO> history = service.findHistory(request.getId(), CLIENT);

        assertThat(history).extracting(StatusChangeDTO::toStatus).containsExactly(RequestStatus.PENDING, RequestStatus.ACCEPTED);
        assertThat(history.get(0).fromStatus()).isNull();
        assertThat(service.findHistory(request.getId(), SERVICE)).hasSize(2);
        assertThatThrownBy(() -> service.findHistory(request.getId(), OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void theListCanBeFilteredByDateAndServiceType() {
        ServiceRequest oldOne = existing(RequestStatus.COMPLETED);
        oldOne.setCreatedAt(java.time.Instant.parse("2026-10-01T15:00:00Z"));
        ServiceRequest recent = existing(RequestStatus.COMPLETED);
        recent.setCreatedAt(java.time.Instant.parse("2026-11-10T04:30:00Z")); // 9 nov, 11:30 p. m. en Colombia
        ServiceRequest otherType = existing(RequestStatus.COMPLETED);
        otherType.setServiceTypeId(99L);
        otherType.setCreatedAt(java.time.Instant.parse("2026-11-09T15:00:00Z"));
        when(repository.findByClientIdOrderByCreatedAtDesc(55L)).thenReturn(List.of(recent, otherType, oldOne));

        assertThat(service.findAll(null, null, null, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-09"), CLIENT))
                .extracting(RequestResponseDTO::getId).containsExactly(recent.getId(), otherType.getId());
        assertThat(service.findAll(null, null, serviceTypeId, null, null, CLIENT))
                .extracting(RequestResponseDTO::getId).containsExactly(recent.getId(), oldOne.getId());
        assertThat(service.findAll(null, null, null, null, null, CLIENT)).hasSize(3);
        assertThatThrownBy(() -> service.findAll(null, null, null, LocalDate.parse("2026-11-09"),
                LocalDate.parse("2026-11-01"), CLIENT)).isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void dispatchWarnsThatNobodyAcceptedTheUrgency() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        RequestResponseDTO result = service.markUnanswered(pending.getId(), SERVICE);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.PENDING);
        verify(notificationClient).notifyUrgentUnanswered(pending);
    }

    @Test
    void onlyTheSystemWarnsAnUnansweredUrgency() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        assertThatThrownBy(() -> service.markUnanswered(pending.getId(), CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(notificationClient, never()).notifyUrgentUnanswered(any());
    }

    @Test
    void theWarningDoesNotApplyIfTheUrgencyIsNoLongerWaiting() {
        ServiceRequest cancelled = existing(RequestStatus.CANCELLED);
        ServiceRequest scheduled = existing(RequestStatus.PENDING);
        scheduled.setMode(RequestMode.SCHEDULED);

        assertThatThrownBy(() -> service.markUnanswered(cancelled.getId(), SERVICE))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REQUEST_NOT_WAITING"));
        assertThatThrownBy(() -> service.markUnanswered(scheduled.getId(), SERVICE))
                .isInstanceOf(BusinessRuleException.class);
        verify(notificationClient, never()).notifyUrgentUnanswered(any());
    }

    @Test
    void systemMustSayWhichProviderItAssigned() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        assertThatThrownBy(() -> service.changeStatus(pending.getId(),
                new ChangeStatusDTO(RequestStatus.ACCEPTED, null), SERVICE))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("providerId"));
    }

    @Test
    void assignedProviderAdvancesStepByStep() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        assertThat(service.changeStatus(accepted.getId(), new ChangeStatusDTO(RequestStatus.ON_THE_WAY, null), PROVIDER)
                .getStatus()).isEqualTo(RequestStatus.ON_THE_WAY);
        assertThat(service.changeStatus(accepted.getId(), new ChangeStatusDTO(RequestStatus.IN_PROGRESS, null), PROVIDER)
                .getStatus()).isEqualTo(RequestStatus.IN_PROGRESS);
    }

    @Test
    void anotherProviderCannotAdvanceTheRequest() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(78L);

        assertThatThrownBy(() -> service.changeStatus(accepted.getId(),
                new ChangeStatusDTO(RequestStatus.ON_THE_WAY, null), PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(repository, never()).save(accepted);
    }

    @Test
    void stepsCannotBeSkipped() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        assertThatThrownBy(() -> service.changeStatus(accepted.getId(),
                new ChangeStatusDTO(RequestStatus.IN_PROGRESS, null), PROVIDER))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_STATUS_TRANSITION");
    }

    @Test
    void onlyTheSystemCompletesARequest() {
        ServiceRequest inProgress = existing(RequestStatus.IN_PROGRESS);
        inProgress.setProviderId(77L);

        assertThatThrownBy(() -> service.changeStatus(inProgress.getId(),
                new ChangeStatusDTO(RequestStatus.COMPLETED, null), PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThat(service.changeStatus(inProgress.getId(), new ChangeStatusDTO(RequestStatus.COMPLETED, null), SERVICE)
                .getStatus()).isEqualTo(RequestStatus.COMPLETED);
    }

    @Test
    void systemExpiresAnOpenScheduledRequest() {
        ServiceRequest open = existingScheduled(RequestStatus.OPEN);

        assertThat(service.changeStatus(open.getId(), new ChangeStatusDTO(RequestStatus.EXPIRED, null), SERVICE)
                .getStatus()).isEqualTo(RequestStatus.EXPIRED);
    }

    @Test
    void cancellingThroughTheStatusEndpointIsRejected() {
        ServiceRequest open = existing(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.changeStatus(open.getId(),
                new ChangeStatusDTO(RequestStatus.CANCELLED, null), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("USE_CANCEL_ENDPOINT");
    }

    @Test
    void scheduledRequestIsAcceptedOnlyThroughAQuote() {
        ServiceRequest open = existingScheduled(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.changeStatus(open.getId(),
                new ChangeStatusDTO(RequestStatus.ACCEPTED, null), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("USE_QUOTE_ACCEPTANCE");
    }

    // ---------- RF4.11: seguimiento en dispatch ----------

    @Test
    void goingOnTheWayStartsTheTrackingAndArrivingEndsIt() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        service.changeStatus(accepted.getId(), new ChangeStatusDTO(RequestStatus.ON_THE_WAY, null), PROVIDER);
        verify(dispatchClient).startTracking(accepted);

        service.changeStatus(accepted.getId(), new ChangeStatusDTO(RequestStatus.IN_PROGRESS, null), PROVIDER);
        verify(dispatchClient).endTracking(accepted.getId());
    }

    @Test
    void cancellingOnTheWayEndsTheTrackingEvenIfDispatchIsDown() {
        ServiceRequest onTheWay = existing(RequestStatus.ON_THE_WAY);
        onTheWay.setProviderId(77L);
        doThrow(new DependencyUnavailableException("dispatch-matchmaking", "sin respuesta"))
                .when(dispatchClient).endTracking(onTheWay.getId());

        assertThat(service.cancel(onTheWay.getId(), new CancelRequestDTO("Ya no lo necesito"), CLIENT).getStatus())
                .isEqualTo(RequestStatus.CANCELLED);
        verify(dispatchClient).endTracking(onTheWay.getId());
    }

    @Test
    void theStatusChangesEvenIfDispatchCannotStartTheTracking() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);
        doThrow(new DependencyUnavailableException("dispatch-matchmaking", "sin respuesta"))
                .when(dispatchClient).startTracking(accepted);

        assertThat(service.changeStatus(accepted.getId(), new ChangeStatusDTO(RequestStatus.ON_THE_WAY, null), PROVIDER)
                .getStatus()).isEqualTo(RequestStatus.ON_THE_WAY);
    }

    @Test
    void theStatusEndpointPointsToTheConversionEndpoint() {
        ServiceRequest pending = existing(RequestStatus.PENDING);

        assertThatThrownBy(() -> service.changeStatus(pending.getId(),
                new ChangeStatusDTO(RequestStatus.OPEN, null), CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("USE_CONVERT_ENDPOINT");
    }

    // ---------- RF3.6: conversión a programada ----------

    private ConvertRequestDTO conversion() {
        return new ConvertRequestDTO("  Calle 8 # 5-30, Centro ", 3L, List.of(slot(Duration.ofDays(1), Duration.ofHours(3))));
    }

    @Test
    void theOwnerConvertsAnUnansweredUrgency() {
        ServiceRequest pending = existing(RequestStatus.PENDING);
        pending.setAgreedValue(new BigDecimal("85000"));
        when(providerDirectory.findProvidersFor(serviceTypeId, 3L)).thenReturn(List.of(201L, 202L));

        RequestResponseDTO result = service.convertToScheduled(pending.getId(), conversion(), CLIENT);

        assertThat(result.getMode()).isEqualTo(RequestMode.SCHEDULED);
        assertThat(result.getStatus()).isEqualTo(RequestStatus.OPEN);
        assertThat(result.getAddress()).isEqualTo("Calle 8 # 5-30, Centro");
        assertThat(result.getZoneId()).isEqualTo(3L);
        assertThat(result.getAgreedValue()).isNull();
        verify(slotRepository).saveAll(anyList());
        verify(dispatchClient).withdrawOffers(pending.getId());
        verify(notificationClient).notifyProviders(pending, List.of(201L, 202L));
        verify(journal).statusChanged(pending, RequestStatus.PENDING, CLIENT, "Convertida de urgente a programada (RF3.6).");
    }

    @Test
    void theConversionStillWorksIfDispatchIsDown() {
        ServiceRequest pending = existing(RequestStatus.PENDING);
        doThrow(new DependencyUnavailableException("dispatch-matchmaking", "sin respuesta"))
                .when(dispatchClient).withdrawOffers(pending.getId());

        assertThat(service.convertToScheduled(pending.getId(), conversion(), CLIENT).getStatus())
                .isEqualTo(RequestStatus.OPEN);
    }

    @Test
    void onlyTheOwnerConvertsAndOnlyAWaitingUrgency() {
        ServiceRequest pending = existing(RequestStatus.PENDING);
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);

        assertThatThrownBy(() -> service.convertToScheduled(pending.getId(), conversion(), OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.convertToScheduled(pending.getId(), conversion(), SERVICE))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.convertToScheduled(accepted.getId(), conversion(), CLIENT))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REQUEST_NOT_CONVERTIBLE"));
    }

    @Test
    void theConversionNeedsAFutureSlot() {
        ServiceRequest pending = existing(RequestStatus.PENDING);
        ConvertRequestDTO past = new ConvertRequestDTO("Calle 8", 3L, List.of(slot(Duration.ofDays(-2), Duration.ofHours(3))));

        assertThatThrownBy(() -> service.convertToScheduled(pending.getId(), past, CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void clientCannotAdvanceItsOwnRequest() {
        ServiceRequest accepted = existing(RequestStatus.ACCEPTED);
        accepted.setProviderId(77L);

        assertThatThrownBy(() -> service.changeStatus(accepted.getId(),
                new ChangeStatusDTO(RequestStatus.ON_THE_WAY, null), CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    private DateSlotDTO slot(Duration fromNow, Duration length) {
        Instant start = NOW.plus(fromNow);
        return new DateSlotDTO(start, start.plus(length));
    }

    private ServiceRequest existingScheduled(RequestStatus status) {
        ServiceRequest request = existing(status);
        request.setMode(RequestMode.SCHEDULED);
        request.setLatitude(null);
        request.setLongitude(null);
        request.setAddress("Calle 10 # 5-20, Neiva");
        request.setZoneId(3L);
        return request;
    }

    private ServiceTypeInfo vehicleServiceType() {
        return new ServiceTypeInfo(serviceTypeId, true, true, new BigDecimal("85000.00"), false, true);
    }

    private ServiceTypeInfo serviceType(boolean active, boolean urgentAllowed) {
        return new ServiceTypeInfo(serviceTypeId, active, urgentAllowed, new BigDecimal("85000.00"), false, false);
    }

    private CreateRequestDTO urgentDto() {
        CreateRequestDTO dto = new CreateRequestDTO();
        dto.setServiceTypeId(serviceTypeId);
        dto.setMode(RequestMode.URGENT);
        dto.setZoneId(3L);
        dto.setDescription("El carro no enciende");
        dto.setLatitude(new BigDecimal("2.927300"));
        dto.setLongitude(new BigDecimal("-75.281900"));
        dto.setVehiclePlate("abc123");
        return dto;
    }

    private CreateRequestDTO scheduledDto() {
        CreateRequestDTO dto = new CreateRequestDTO();
        dto.setServiceTypeId(serviceTypeId);
        dto.setMode(RequestMode.SCHEDULED);
        dto.setZoneId(3L);
        dto.setDescription("Revisar la nevera, no enfría");
        dto.setAddress("Calle 10 # 5-20, Neiva");
        dto.setDateSlots(List.of(slot(Duration.ofDays(1), Duration.ofHours(3))));
        return dto;
    }

    private ServiceRequest existing(RequestStatus status) {
        ServiceRequest request = new ServiceRequest();
        request.setId(ids.incrementAndGet());
        request.setClientId(55L);
        request.setServiceTypeId(serviceTypeId);
        request.setMode(RequestMode.URGENT);
        request.setStatus(status);
        request.setDescription("Solicitud existente");
        request.setLatitude(new BigDecimal("2.927300"));
        request.setLongitude(new BigDecimal("-75.281900"));
        when(repository.findById(request.getId())).thenReturn(Optional.of(request));
        return request;
    }
}
