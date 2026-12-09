package co.fixgo.request.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.request.config.SecurityConfig;
import co.fixgo.request.dto.PhotoResponseDTO;
import co.fixgo.request.security.ApiSecurityErrorHandler;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.security.JwtCurrentActorProvider;
import co.fixgo.request.services.PhotoService;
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
 * Capa HTTP de las fotos: rutas, validación y códigos de respuesta.
 */
@WebMvcTest(PhotoController.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, JwtCurrentActorProvider.class})
class PhotoControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PhotoService photoService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private JwtRequestPostProcessor user(Long userId, String role) {
        return jwt().jwt(token -> token.claim("userId", userId).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private final PhotoResponseDTO photo = new PhotoResponseDTO(1L, "https://cdn.fixgo.co/a.jpg", 1,
            Instant.parse("2026-12-09T15:00:00Z"));

    @Test
    void addingAPhotoAnswers201() throws Exception {
        when(photoService.add(eq(10L), any(), any(CurrentActor.class))).thenReturn(photo);

        mockMvc.perform(post("/api/v1/requests/10/photos").with(user(55L, "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fileUrl\":\"https://cdn.fixgo.co/a.jpg\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.position").value(1));
    }

    @Test
    void thePhotoMustBeAnHttpsAddress() throws Exception {
        mockMvc.perform(post("/api/v1/requests/10/photos").with(user(55L, "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fileUrl\":\"ftp://x/a.jpg\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.fileUrl").exists());
    }

    @Test
    void listingAndDeleting() throws Exception {
        when(photoService.findAll(eq(10L), any(CurrentActor.class))).thenReturn(List.of(photo));

        mockMvc.perform(get("/api/v1/requests/10/photos").with(user(55L, "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].fileUrl").value("https://cdn.fixgo.co/a.jpg"));
        mockMvc.perform(delete("/api/v1/requests/10/photos/1").with(user(55L, "CLIENT")))
                .andExpect(status().isNoContent());
        verify(photoService).delete(eq(10L), eq(1L), any(CurrentActor.class));
    }
}
