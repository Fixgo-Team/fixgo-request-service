-- V8: fotos de una solicitud (RF3.1, RF3.2; diseño de la G2, request_photos).
-- Hasta 3 en una urgencia y 5 en una programada: el tope de 5 lo garantiza la base y el de 3 el servicio.
-- Se guarda la dirección del archivo ya subido al almacenamiento (ADR-007).

CREATE TABLE request_photos (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    request_id BIGINT       NOT NULL,
    file_url   VARCHAR(500) NOT NULL,
    position   TINYINT      NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_request_photos PRIMARY KEY (id),

    -- Cada foto ocupa una posición distinta dentro de la solicitud
    CONSTRAINT uq_request_photos_request_position UNIQUE (request_id, position),

    -- RF3.1 / RF3.2: como máximo 5 fotos
    CONSTRAINT chk_rp_position CHECK (position BETWEEN 1 AND 5),

    CONSTRAINT fk_request_photos_service_requests
        FOREIGN KEY (request_id) REFERENCES service_requests (id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
