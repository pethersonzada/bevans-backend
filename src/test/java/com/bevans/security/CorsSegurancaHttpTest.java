package com.bevans.security;

import com.bevans.controller.TurmaController;
import com.bevans.controller.PresencaController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {TurmaController.class, PresencaController.class})
@Import({SecurityConfig.class, AccessPolicy.class})
@TestPropertySource(properties = "app.cors.allowed-origins=https://bevans-webapp.vercel.app,https://bevans-webapp-git-staging-pethersonzadas-projects.vercel.app")
class CorsSegurancaHttpTest extends BaseAutorizacaoHttpTest {
    @ParameterizedTest
    @ValueSource(strings = {"https://bevans-webapp.vercel.app", "https://bevans-webapp-git-staging-pethersonzadas-projects.vercel.app"})
    void preflightAutorizaEscritaDoPainel(String origem) throws Exception {
        mvc.perform(options("/turmas")
                .header("Origin", origem)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization, content-type"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", origem))
            .andExpect(header().string("Access-Control-Allow-Headers", "authorization, content-type"));
    }
    @Test void cabecalhosProtegemRespostasDeErroECache() throws Exception {
        mvc.perform(get("/turmas/motorista/13").secure(true))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("X-Content-Type-Options","nosniff"))
            .andExpect(header().string("X-Frame-Options","DENY"))
            .andExpect(header().exists("Strict-Transport-Security"))
            .andExpect(header().exists("Cache-Control"));
    }
    @Test void preflightOrigemNaoAutorizada() throws Exception {
        mvc.perform(options("/turmas/13/passageiros")
                .header("Origin", "https://hostil.exemplo.test")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.erro").isString())
            .andExpect(jsonPath("$.timestamp").exists())
            .andExpect(jsonPath("$.caminho")
                    .value("/turmas/13/passageiros"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
    @Test void presencaLegadaRespeitaAllowlistCentral() throws Exception {
        mvc.perform(options("/presenca/marcar")
                .header("Origin", "https://hostil.exemplo.test")
                .header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mvc.perform(options("/presenca/marcar")
                .header("Origin", "https://bevans-webapp.vercel.app")
                .header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin","https://bevans-webapp.vercel.app"));
    }
    @Test void origemLocalNaoEhPermitidaQuandoAmbienteRestrito() throws Exception {
        mvc.perform(options("/turmas/13/passageiros")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.erro").isString())
            .andExpect(jsonPath("$.timestamp").exists())
            .andExpect(jsonPath("$.caminho")
                    .value("/turmas/13/passageiros"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
