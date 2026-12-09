-- V7: mensajes entre el cliente y cada profesional de una solicitud (RF5.4; diseño de la G2, messages).
-- Una conversación por pareja: provider_id indica con qué profesional habla el cliente (el que cotiza o el asignado).
-- Un mensaje tiene texto, foto o ambos. Nunca se borran (RN-08).

CREATE TABLE messages (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    request_id  BIGINT       NOT NULL,
    provider_id BIGINT       NOT NULL,
    sender_id   BIGINT       NOT NULL,
    sender_role ENUM('CLIENT', 'PROVIDER') NOT NULL,
    body        TEXT         NULL,
    photo_url   VARCHAR(500) NULL,
    sent_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_messages PRIMARY KEY (id),

    -- RF5.4: un mensaje tiene texto, foto o ambos
    CONSTRAINT chk_msg_content CHECK (body IS NOT NULL OR photo_url IS NOT NULL),

    CONSTRAINT fk_messages_service_requests
        FOREIGN KEY (request_id) REFERENCES service_requests (id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- RF5.4: una conversación en orden
CREATE INDEX idx_msg_request_provider_sent ON messages (request_id, provider_id, sent_at);
