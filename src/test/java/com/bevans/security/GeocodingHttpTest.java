package com.bevans.security;

import com.bevans.controller.GeocodingController;
import com.bevans.service.GeocodingService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = GeocodingController.class)
@Import({SecurityConfig.class, AccessPolicy.class})
class GeocodingHttpTest extends BaseAutorizacaoHttpTest {
    @MockitoBean GeocodingService service;
    private static final String BUSCA = "{\"query\":\"Rua Exemplo\",\"mode\":\"SUGGESTIONS\"}";

    @Test void exigeTokenEPermiteCadastroAntesDoPerfil() throws Exception {
        mvc.perform(post("/geocoding/search").contentType("application/json").content(BUSCA)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        when(service.buscar(eq("uid-novo"), any())).thenReturn(List.of());
        try (var ignored = firebase("valido", "uid-novo")) {
            mvc.perform(post("/geocoding/search").header("Authorization", "Bearer valido")
                            .contentType("application/json").content(BUSCA))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(header().exists("X-Geocoding-Attribution")).andExpect(jsonPath("$.results").isArray());
        }
        verify(service).buscar(eq("uid-novo"), any());
    }

    @Test void preservaRetryAfterEm429() throws Exception {
        when(service.buscar(any(), any())).thenThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite.") {
            @Override public HttpHeaders getHeaders() {
                var headers = new HttpHeaders();
                headers.set("Retry-After", "60");
                return headers;
            }
        });
        try (var ignored = firebase("valido", "uid-novo")) {
            mvc.perform(post("/geocoding/search").header("Authorization", "Bearer valido").contentType("application/json").content(BUSCA))
                    .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        }
    }
}
