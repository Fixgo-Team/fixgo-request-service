-- V4: cotizaciones de las solicitudes programadas (RF3.7, RF3.8; fixgo-docs, 06-work-order-service/data-model.md).
-- Una cotización por profesional y solicitud (RF3.7) y como máximo una aceptada por solicitud (RN-04, BD-05).
-- provider_id es una llave foránea LÓGICA (BD-03): el profesional vive en catalog-provider-service.
-- MySQL no tiene índices únicos parciales: accepted_request_id es una columna generada que solo vale request_id
-- cuando la cotización está ACCEPTED (si no, NULL), y su UNIQUE admite muchos NULL pero un solo valor por solicitud.

CREATE TABLE quotes (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    request_id          BIGINT        NOT NULL,
    provider_id         BIGINT        NOT NULL,
    date_slot_id        BIGINT        NULL,
    price               DECIMAL(10,2) NOT NULL,
    proposed_date       TIMESTAMP     NOT NULL,
    duration_minutes    INT           NOT NULL,
    valid_until         TIMESTAMP     NOT NULL,
    status              ENUM('OPEN', 'ACCEPTED', 'REJECTED', 'OUTDATED', 'EXPIRED') NOT NULL DEFAULT 'OPEN',
    accepted_request_id BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'ACCEPTED' THEN request_id END) STORED,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT pk_quotes PRIMARY KEY (id),

    -- RF3.7: una cotización por profesional y solicitud
    CONSTRAINT uq_quotes_request_provider UNIQUE (request_id, provider_id),

    -- RN-04: como máximo una cotización aceptada por solicitud
    CONSTRAINT uq_quotes_accepted_request UNIQUE (accepted_request_id),

    -- RF3.7: el precio en COP es positivo
    CONSTRAINT chk_quotes_price CHECK (price > 0),

    -- RF3.7: la duración (minutos) es positiva
    CONSTRAINT chk_quotes_duration CHECK (duration_minutes > 0),

    -- RF3.7: la validez es de máximo 7 días
    CONSTRAINT chk_quotes_validity CHECK (valid_until <= created_at + INTERVAL 7 DAY),

    CONSTRAINT fk_quotes_service_requests
        FOREIGN KEY (request_id) REFERENCES service_requests (id) ON DELETE RESTRICT,

    -- RF3.3: al editar una programada se reemplazan sus franjas; la cotización ya quedó OUTDATED y pierde la franja
    CONSTRAINT fk_quotes_request_date_slots
        FOREIGN KEY (date_slot_id) REFERENCES request_date_slots (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- RF3.7: cotizaciones propuestas en una franja (columna FK)
CREATE INDEX idx_quotes_date_slot_id ON quotes (date_slot_id);

-- RF3.8: cotizaciones de un profesional (sus cotizaciones enviadas)
CREATE INDEX idx_quotes_provider_status ON quotes (provider_id, status);
