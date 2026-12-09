package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.request.dto.AddPhotoDTO;
import co.fixgo.request.dto.PhotoResponseDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestPhoto;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.RequestPhotoRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * RF3.1 y RF3.2: límite de fotos por modo, posiciones, quién las cambia y quién las ve.
 */
class PhotoServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00Z");
    private static final CurrentActor OWNER = new CurrentActor(55L, ActorRole.CLIENT);
    private static final CurrentActor OTHER_CLIENT = new CurrentActor(56L, ActorRole.CLIENT);
    private static final CurrentActor PROVIDER = new CurrentActor(201L, ActorRole.PROVIDER);
    private static final AddPhotoDTO PHOTO = new AddPhotoDTO(" https://cdn.fixgo.co/a.jpg ");

    private final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
    private final RequestPhotoRepository photos = mock(RequestPhotoRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final PhotoServiceImpl service = new PhotoServiceImpl(requests, photos, audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private ServiceRequest request;

    @BeforeEach
    void setUp() {
        request = new ServiceRequest();
        request.setId(10L);
        request.setClientId(55L);
        request.setMode(RequestMode.URGENT);
        request.setStatus(RequestStatus.PENDING);
        when(requests.findById(10L)).thenReturn(Optional.of(request));
        when(photos.save(any(RequestPhoto.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private List<RequestPhoto> photosAt(int... positions) {
        return java.util.Arrays.stream(positions).mapToObj(p -> new RequestPhoto(10L, "https://x/" + p, p, NOW)).toList();
    }

    @Test
    void theOwnerAddsAPhotoInTheFirstFreePosition() {
        when(photos.findByRequestIdOrderByPositionAsc(10L)).thenReturn(photosAt(1, 3));

        PhotoResponseDTO added = service.add(10L, PHOTO, OWNER);

        assertThat(added.position()).isEqualTo(2);
        assertThat(added.fileUrl()).isEqualTo("https://cdn.fixgo.co/a.jpg");
        assertThat(added.createdAt()).isEqualTo(NOW);
        verify(audit).record(OWNER, "PHOTO_ADDED", "photos", 10L, "posición 2");
    }

    @Test
    void anUrgencyAdmitsThreePhotosAndAScheduledRequestFive() {
        when(photos.findByRequestIdOrderByPositionAsc(10L)).thenReturn(photosAt(1, 2, 3));
        assertThatThrownBy(() -> service.add(10L, PHOTO, OWNER))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getCode()).isEqualTo("PHOTO_LIMIT"));

        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        assertThat(service.add(10L, PHOTO, OWNER).position()).isEqualTo(4);

        when(photos.findByRequestIdOrderByPositionAsc(10L)).thenReturn(photosAt(1, 2, 3, 4, 5));
        assertThatThrownBy(() -> service.add(10L, PHOTO, OWNER)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void onlyTheOwnerChangesPhotosAndOnlyWhileEditable() {
        assertThatThrownBy(() -> service.add(10L, PHOTO, OTHER_CLIENT)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.add(10L, PHOTO, PROVIDER)).isInstanceOf(ForbiddenOperationException.class);

        request.setStatus(RequestStatus.ACCEPTED);
        assertThatThrownBy(() -> service.add(10L, PHOTO, OWNER))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo("REQUEST_NOT_EDITABLE"));
        assertThatThrownBy(() -> service.delete(10L, 1L, OWNER)).isInstanceOf(BusinessRuleException.class);
        verify(photos, never()).save(any());
    }

    @Test
    void theOwnerDeletesAPhoto() {
        RequestPhoto photo = new RequestPhoto(10L, "https://x/1", 1, NOW);
        when(photos.findByIdAndRequestId(1L, 10L)).thenReturn(Optional.of(photo));
        when(photos.findByIdAndRequestId(2L, 10L)).thenReturn(Optional.empty());

        service.delete(10L, 1L, OWNER);

        verify(photos).delete(photo);
        verify(audit).record(OWNER, "PHOTO_REMOVED", "photos", 10L, "posición 1");
        assertThatThrownBy(() -> service.delete(10L, 2L, OWNER)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void whoSeesThePhotos() {
        when(photos.findByRequestIdOrderByPositionAsc(10L)).thenReturn(photosAt(1));

        assertThat(service.findAll(10L, OWNER)).hasSize(1);
        assertThat(service.findAll(10L, PROVIDER)).hasSize(1);                     // abierta: cualquier profesional
        assertThat(service.findAll(10L, new CurrentActor(1L, ActorRole.ADMIN))).hasSize(1);
        assertThat(service.findAll(10L, new CurrentActor(9L, ActorRole.SERVICE))).hasSize(1);
        assertThatThrownBy(() -> service.findAll(10L, OTHER_CLIENT)).isInstanceOf(ForbiddenOperationException.class);

        request.setStatus(RequestStatus.ACCEPTED);
        request.setProviderId(202L);
        assertThatThrownBy(() -> service.findAll(10L, PROVIDER)).isInstanceOf(ForbiddenOperationException.class);
        assertThat(service.findAll(10L, new CurrentActor(202L, ActorRole.PROVIDER))).hasSize(1);
    }

    @Test
    void aMissingRequestIsNotFound() {
        when(requests.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findAll(99L, OWNER)).isInstanceOf(ResourceNotFoundException.class);
    }
}
