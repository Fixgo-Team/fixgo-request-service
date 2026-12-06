package co.fixgo.request.models;

/**
 * Estados de una cotización (RF3.7, RF3.8, RF3.3). Identificadores propuestos: el SRS no los nombra (Q-017).
 */
public enum QuoteStatus {

    /** Enviada por el profesional, esperando la decisión del cliente. */
    OPEN,

    /** El cliente la aceptó: el profesional queda asignado (RN-04: solo una por solicitud). */
    ACCEPTED,

    /** El cliente aceptó otra, o la solicitud se canceló. */
    REJECTED,

    /** El cliente modificó la solicitud después de recibirla (RF3.3): el profesional debe cotizar de nuevo. */
    OUTDATED,

    /** Pasó su fecha de validez sin ser aceptada (RF3.7). */
    EXPIRED
}
