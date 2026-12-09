package co.fixgo.request.schedulers;

import co.fixgo.request.services.DeadlineService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Temporizador de los plazos (RF3.9). Lee los plazos de la base en cada pasada (RNF-29); cada uno se cumple en su
 * propia transacción y con su fila bloqueada, así varias instancias pueden correr a la vez.
 */
@Component
@ConditionalOnProperty(prefix = "fixgo.deadlines.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DeadlineScheduler {

    private static final Logger log = LoggerFactory.getLogger(DeadlineScheduler.class);

    private final DeadlineService deadlineService;

    public DeadlineScheduler(DeadlineService deadlineService) {
        this.deadlineService = deadlineService;
    }

    @Scheduled(fixedDelayString = "${fixgo.deadlines.scheduler.delay:60s}")
    public void tick() {
        try {
            deadlineService.expireOverdueQuotes();
        } catch (RuntimeException ex) {
            log.error("No se pudieron vencer las cotizaciones", ex);
        }
        for (Long id : deadlineService.findDueDeadlineIds()) {
            try {
                deadlineService.process(id);
            } catch (RuntimeException ex) {
                // Un plazo con error no frena a los demás; se reintenta en la siguiente pasada
                log.error("Falló el plazo {}", id, ex);
            }
        }
    }
}
