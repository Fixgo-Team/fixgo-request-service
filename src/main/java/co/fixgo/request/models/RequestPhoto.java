package co.fixgo.request.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Foto de una solicitud (RF3.1, RF3.2): la dirección del archivo ya subido y su posición (1 a 5).
 */
@Entity
@Table(name = "request_photos")
public class RequestPhoto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "request_id", nullable = false, updatable = false)
    private Long requestId;

    @Column(name = "file_url", nullable = false, length = 500, updatable = false)
    private String fileUrl;

    // TINYINT en la tabla (V8): una posición de 1 a 5
    @JdbcTypeCode(SqlTypes.TINYINT)
    @Column(name = "position", nullable = false, updatable = false)
    private int position;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RequestPhoto() {
    }

    public RequestPhoto(Long requestId, String fileUrl, int position, Instant createdAt) {
        this.requestId = requestId;
        this.fileUrl = fileUrl;
        this.position = position;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRequestId() {
        return requestId;
    }

    public String getFileUrl() {
        return fileUrl;
    }

    public int getPosition() {
        return position;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
