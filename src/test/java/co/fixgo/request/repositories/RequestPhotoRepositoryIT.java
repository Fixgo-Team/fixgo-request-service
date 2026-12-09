package co.fixgo.request.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestPhoto;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.support.MySqlContainerConfig;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;

/**
 * La tabla request_photos (V8) contra MySQL 8 real: posiciones únicas y de 1 a 5.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfig.class)
class RequestPhotoRepositoryIT {

    @Autowired
    private RequestPhotoRepository photos;

    @Autowired
    private ServiceRequestRepository requests;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private Long requestId;

    @BeforeEach
    void setUp() {
        ServiceRequest request = new ServiceRequest();
        request.setClientId(55L);
        request.setServiceTypeId(7L);
        request.setMode(RequestMode.URGENT);
        request.setStatus(RequestStatus.PENDING);
        request.setDescription("El carro no enciende");
        request.setLatitude(new BigDecimal("2.927300"));
        request.setLongitude(new BigDecimal("-75.281900"));
        requestId = requests.saveAndFlush(request).getId();
    }

    @Test
    void photosAreReadByPosition() {
        RequestPhoto second = photos.saveAndFlush(new RequestPhoto(requestId, "https://x/2", 2, now));
        photos.saveAndFlush(new RequestPhoto(requestId, "https://x/1", 1, now));

        assertThat(photos.findByRequestIdOrderByPositionAsc(requestId)).extracting(RequestPhoto::getPosition).containsExactly(1, 2);
        assertThat(photos.findByIdAndRequestId(second.getId(), requestId)).isPresent();
        assertThat(photos.findByIdAndRequestId(second.getId(), requestId + 1)).isEmpty();
    }

    @Test
    void twoPhotosCannotShareAPosition() {
        photos.saveAndFlush(new RequestPhoto(requestId, "https://x/1", 1, now));

        assertThatThrownBy(() -> photos.saveAndFlush(new RequestPhoto(requestId, "https://x/otra", 1, now)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void theDatabaseAdmitsAtMostFivePhotos() {
        assertThatThrownBy(() -> photos.saveAndFlush(new RequestPhoto(requestId, "https://x/6", 6, now)))
                .isInstanceOf(DataAccessException.class);
    }
}
