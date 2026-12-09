package co.fixgo.request.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa el temporizador de los plazos (RF3.9). Se apaga con DEADLINES_SCHEDULER_ENABLED=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "fixgo.deadlines.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
