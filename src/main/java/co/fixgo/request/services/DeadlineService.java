package co.fixgo.request.services;

import java.util.List;

/**
 * Cumplimiento de los plazos guardados en la base (RF3.9, RNF-29). Lo llama el temporizador.
 */
public interface DeadlineService {

    /** Ids de los plazos pendientes que ya vencieron. */
    List<Long> findDueDeadlineIds();

    /** Cumple un plazo en su propia transacción; si otra instancia lo tiene bloqueado, no hace nada. */
    void process(Long deadlineId);

    /** RF3.7: marca EXPIRED las cotizaciones abiertas cuya validez ya pasó. @return cuántas cambió */
    int expireOverdueQuotes();
}
