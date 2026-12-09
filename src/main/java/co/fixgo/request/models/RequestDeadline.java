package co.fixgo.request.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Plazo de una solicitud guardado en la base (RNF-29), por ejemplo el vencimiento de RF3.9.
 */
@Entity
@Table(name = "request_deadlines")
public class RequestDeadline {

    /** Tipos de plazo (columna deadline_type). */
    public enum Type { SCHEDULED_EXPIRY, ON_THE_WAY_DELAY }

    /** Estados del plazo (columna status). */
    public enum Status { PENDING, FIRED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "request_id", nullable = false, updatable = false)
    private Long requestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "deadline_type", nullable = false, updatable = false)
    private Type type;

    @Column(name = "cycle", nullable = false, updatable = false)
    private int cycle = 1;

    @Column(name = "due_at", nullable = false, updatable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.PENDING;

    protected RequestDeadline() {
    }

    public RequestDeadline(Long requestId, Type type, Instant dueAt) {
        this.requestId = requestId;
        this.type = type;
        this.dueAt = dueAt;
    }

    public boolean isPending() {
        return status == Status.PENDING;
    }

    public void fire() {
        this.status = Status.FIRED;
    }

    public void cancel() {
        this.status = Status.CANCELLED;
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

    public Type getType() {
        return type;
    }

    public int getCycle() {
        return cycle;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public Status getStatus() {
        return status;
    }
}
