package co.fixgo.request.services.impl;

import co.fixgo.request.dto.AddPhotoDTO;
import co.fixgo.request.dto.PhotoResponseDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestPhoto;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.RequestPhotoRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import co.fixgo.request.services.PhotoService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RF3.1 y RF3.2: hasta 3 fotos en una urgencia y 5 en una programada. Cada foto ocupa la primera posición libre.
 */
@Service
public class PhotoServiceImpl implements PhotoService {

    static final int MAX_URGENT = 3;
    static final int MAX_SCHEDULED = 5;

    private final ServiceRequestRepository requests;
    private final RequestPhotoRepository photos;
    private final AuditService audit;
    private final Clock clock;

    public PhotoServiceImpl(ServiceRequestRepository requests, RequestPhotoRepository photos, AuditService audit,
                            Clock clock) {
        this.requests = requests;
        this.photos = photos;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public PhotoResponseDTO add(Long requestId, AddPhotoDTO dto, CurrentActor actor) {
        ServiceRequest request = editableByOwner(requestId, actor);
        int max = request.getMode() == RequestMode.URGENT ? MAX_URGENT : MAX_SCHEDULED;
        Set<Integer> taken = photos.findByRequestIdOrderByPositionAsc(requestId).stream()
                .map(RequestPhoto::getPosition).collect(Collectors.toSet());
        int position = IntStream.rangeClosed(1, max).filter(p -> !taken.contains(p)).findFirst()
                .orElseThrow(() -> new BusinessRuleException("PHOTO_LIMIT",
                        "Una solicitud " + (max == MAX_URGENT ? "urgente" : "programada") + " admite máximo " + max + " fotos."));
        RequestPhoto saved = photos.save(new RequestPhoto(requestId, dto.fileUrl().trim(), position,
                Instant.now(clock).truncatedTo(ChronoUnit.SECONDS)));
        audit.record(actor, "PHOTO_ADDED", "photos", requestId, "posición " + position);
        return PhotoResponseDTO.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PhotoResponseDTO> findAll(Long requestId, CurrentActor actor) {
        ServiceRequest request = getOrThrow(requestId);
        if (!canSee(request, actor)) {
            throw new ForbiddenOperationException("No tienes permiso para ver las fotos de esta solicitud.");
        }
        return photos.findByRequestIdOrderByPositionAsc(requestId).stream().map(PhotoResponseDTO::from).toList();
    }

    @Override
    @Transactional
    public void delete(Long requestId, Long photoId, CurrentActor actor) {
        editableByOwner(requestId, actor);
        RequestPhoto photo = photos.findByIdAndRequestId(photoId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("La foto " + photoId + " no existe."));
        photos.delete(photo);
        audit.record(actor, "PHOTO_REMOVED", "photos", requestId, "posición " + photo.getPosition());
    }

    private boolean canSee(ServiceRequest request, CurrentActor actor) {
        return switch (actor.role()) {
            case ADMIN, SERVICE -> true;
            case CLIENT -> request.getClientId().equals(actor.userId());
            case PROVIDER -> actor.userId().equals(request.getProviderId()) || request.getStatus().isEditable();
        };
    }

    private ServiceRequest editableByOwner(Long requestId, CurrentActor actor) {
        ServiceRequest request = getOrThrow(requestId);
        if (!actor.is(ActorRole.CLIENT) || !request.getClientId().equals(actor.userId())) {
            throw new ForbiddenOperationException("Solo el cliente dueño cambia las fotos de la solicitud.");
        }
        if (!request.getStatus().isEditable()) {
            throw new BusinessRuleException("REQUEST_NOT_EDITABLE",
                    "Las fotos ya no se pueden cambiar porque la solicitud está " + request.getStatus().label() + ".");
        }
        return request;
    }

    private ServiceRequest getOrThrow(Long id) {
        return requests.findById(id).orElseThrow(() -> new ResourceNotFoundException("La solicitud " + id + " no existe."));
    }
}
