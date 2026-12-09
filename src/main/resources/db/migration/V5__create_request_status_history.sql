-- V5: historial de estados de cada solicitud (RF4.5, RF4.6, RN-08; diseño de la G2, request_status_history).
-- Nunca se borra ni se edita: cada cambio agrega una fila. from_status es NULL en la creación.
-- cycle queda en 1 hasta que exista la reapertura por garantía (RF4.9).

CREATE TABLE request_status_history (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    request_id      BIGINT       NOT NULL,
    cycle           INT          NOT NULL DEFAULT 1,
    from_status     ENUM('PENDING', 'OPEN', 'ACCEPTED', 'ON_THE_WAY', 'IN_PROGRESS',
                         'COMPLETED', 'CANCELLED', 'EXPIRED') NULL,
    to_status       ENUM('PENDING', 'OPEN', 'ACCEPTED', 'ON_THE_WAY', 'IN_PROGRESS',
                         'COMPLETED', 'CANCELLED', 'EXPIRED') NOT NULL,
    changed_by      BIGINT       NULL,
    changed_by_role ENUM('CLIENT', 'PROVIDER', 'ADMIN', 'SERVICE') NULL,
    reason          VARCHAR(500) NULL,
    changed_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_request_status_history PRIMARY KEY (id),

    -- RF3.4: un cambio a CANCELLED registra el motivo
    CONSTRAINT chk_rsh_cancel_reason CHECK (to_status <> 'CANCELLED' OR reason IS NOT NULL),

    -- RF4.9: los ciclos de ejecución empiezan en 1
    CONSTRAINT chk_rsh_cycle CHECK (cycle >= 1),

    CONSTRAINT fk_request_status_history_service_requests
        FOREIGN KEY (request_id) REFERENCES service_requests (id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- RF4.6: el historial de una solicitud en orden
CREATE INDEX idx_rsh_request_changed ON request_status_history (request_id, changed_at);
