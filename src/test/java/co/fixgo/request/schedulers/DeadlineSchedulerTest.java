package co.fixgo.request.schedulers;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.request.services.DeadlineService;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Un plazo con error no frena a los demás, y un fallo al vencer cotizaciones no frena los plazos.
 */
class DeadlineSchedulerTest {

    @Test
    void processesEveryDueDeadlineEvenIfOneFails() {
        DeadlineService service = mock(DeadlineService.class);
        when(service.expireOverdueQuotes()).thenThrow(new IllegalStateException("falla"));
        when(service.findDueDeadlineIds()).thenReturn(List.of(1L, 2L));
        doThrow(new IllegalStateException("falla")).when(service).process(1L);

        new DeadlineScheduler(service).tick();

        verify(service).process(1L);
        verify(service).process(2L);
    }
}
