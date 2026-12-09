package co.fixgo.request.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.request.config.SecurityConfig;
import co.fixgo.request.dto.MessageResponseDTO;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.ApiSecurityErrorHandler;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.security.JwtCurrentActorProvider;
import co.fixgo.request.services.MessageService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Capa HTTP del chat: rutas, validación del cuerpo y códigos de respuesta.
 */
@WebMvcTest(MessageController.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, JwtCurrentActorProvider.class})
class MessageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MessageService messageService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private JwtRequestPostProcessor user(Long userId, String role) {
        return jwt().jwt(token -> token.claim("userId", userId).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private MessageResponseDTO message() {
        return new MessageResponseDTO(1L, 10L, 201L, 55L, ActorRole.CLIENT, "Hola", null,
                Instant.parse("2026-12-09T15:00:00Z"));
    }

    @Test
    void sendingAMessageAnswers201() throws Exception {
        when(messageService.send(eq(10L), any(), any(CurrentActor.class))).thenReturn(message());

        mockMvc.perform(post("/api/v1/requests/10/messages").with(user(55L, "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"providerId\":201,\"body\":\"Hola\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.body").value("Hola"))
                .andExpect(jsonPath("$.data.senderRole").value("CLIENT"));
    }

    @Test
    void aPhotoMustBeHttps() throws Exception {
        mockMvc.perform(post("/api/v1/requests/10/messages").with(user(55L, "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerId\":201,\"photoUrl\":\"http://inseguro.example/f.jpg\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.photoUrl").exists());
    }

    @Test
    void readingAConversation() throws Exception {
        when(messageService.findConversation(eq(10L), eq(201L), any(CurrentActor.class))).thenReturn(List.of(message()));

        mockMvc.perform(get("/api/v1/requests/10/messages").param("providerId", "201").with(user(55L, "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].providerId").value(201));
    }
}
