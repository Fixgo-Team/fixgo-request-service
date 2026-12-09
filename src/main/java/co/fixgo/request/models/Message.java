package co.fixgo.request.models;

import co.fixgo.request.security.ActorRole;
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
 * Mensaje de la conversación entre el cliente y un profesional de la solicitud (RF5.4).
 */
@Entity
@Table(name = "messages")
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "request_id", nullable = false, updatable = false)
    private Long requestId;

    // Profesional de la conversación (el que cotiza o el asignado)
    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "sender_id", nullable = false, updatable = false)
    private Long senderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "sender_role", nullable = false, updatable = false)
    private ActorRole senderRole;

    @Column(name = "body", columnDefinition = "TEXT", updatable = false)
    private String body;

    @Column(name = "photo_url", length = 500, updatable = false)
    private String photoUrl;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    protected Message() {
    }

    public Message(Long requestId, Long providerId, Long senderId, ActorRole senderRole, String body, String photoUrl,
                   Instant sentAt) {
        this.requestId = requestId;
        this.providerId = providerId;
        this.senderId = senderId;
        this.senderRole = senderRole;
        this.body = body;
        this.photoUrl = photoUrl;
        this.sentAt = sentAt;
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

    public Long getProviderId() {
        return providerId;
    }

    public Long getSenderId() {
        return senderId;
    }

    public ActorRole getSenderRole() {
        return senderRole;
    }

    public String getBody() {
        return body;
    }

    public String getPhotoUrl() {
        return photoUrl;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
