package co.fixgo.request.config;

import co.fixgo.request.clients.DispatchClient;
import co.fixgo.request.clients.DispatchRestClient;
import co.fixgo.request.clients.FakeDispatchClient;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Elige el cliente de cada servicio: el REST real si su dirección está configurada, o el simulado si no
 * (desarrollo local y pruebas). Los servicios de negocio solo conocen las interfaces de clients/.
 */
@Configuration
@EnableConfigurationProperties(ClientsProperties.class)
public class ClientsConfig {

    private static final Logger log = LoggerFactory.getLogger(ClientsConfig.class);

    @Bean
    public DispatchClient dispatchClient(ClientsProperties properties) {
        if (!properties.dispatch().configured()) {
            log.warn("DISPATCH_BASE_URL no está configurada: se usa el cliente simulado de dispatch-matchmaking");
            return new FakeDispatchClient();
        }
        return new DispatchRestClient(restClientBuilder(properties.dispatch().baseUrl(), properties).build());
    }

    /** RestClient con el tiempo máximo de RNF-12 y el token de servicio en cada llamada. */
    static RestClient.Builder restClientBuilder(String baseUrl, ClientsProperties properties) {
        Duration timeout = properties.timeout();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
        if (properties.serviceToken() != null && !properties.serviceToken().isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.serviceToken());
        }
        return builder;
    }
}
