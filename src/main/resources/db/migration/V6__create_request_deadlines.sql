-- V6: plazos de las solicitudes (RF3.9; diseño de la G2, request_deadlines).
-- Los plazos viven en la base del servicio y no en memoria (RNF-29): cualquier instancia puede cumplirlos.
-- SCHEDULED_EXPIRY: una programada sin cotización aceptada vence 7 días después de crearse o convertirse.
-- ON_THE_WAY_DELAY queda reservado para el aviso de demora en camino.

CREATE TABLE request_deadlines (
    id            BIGINT    NOT NULL AUTO_INCREMENT,
    request_id    BIGINT    NOT NULL,
    deadline_type ENUM('SCHEDULED_EXPIRY', 'ON_THE_WAY_DELAY') NOT NULL,
    cycle         INT       NOT NULL DEFAULT 1,
    due_at        TIMESTAMP NOT NULL,
    status        ENUM('PENDING', 'FIRED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT pk_request_deadlines PRIMARY KEY (id),

    -- Un plazo de cada tipo por solicitud y ciclo
    CONSTRAINT uq_request_deadlines_request_type_cycle UNIQUE (request_id, deadline_type, cycle),

    -- RF4.9: los ciclos de ejecución empiezan en 1
    CONSTRAINT chk_rd_cycle CHECK (cycle >= 1),

    CONSTRAINT fk_request_deadlines_service_requests
        FOREIGN KEY (request_id) REFERENCES service_requests (id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- RNF-29: el temporizador toma los plazos pendientes que ya vencieron
CREATE INDEX idx_rd_status_due ON request_deadlines (status, due_at);
