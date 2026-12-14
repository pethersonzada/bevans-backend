package com.bevans.security;

import com.bevans.controller.MapboxGatewayController;
import com.bevans.service.MapboxGateway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers=MapboxGatewayController.class)
@Import({SecurityConfig.class,AccessPolicy.class})
class MapboxGatewayHttpTest extends BaseAutorizacaoHttpTest {
    @MockitoBean MapboxGateway gateway;
    private static final String PEDIDO="{\"revisao\":0,\"inicio\":1,\"fim\":2,\"tentativa\":\"RAIO\"}";
    @Test void semFirebaseNaoAcessaGateway() throws Exception {
        mvc.perform(post("/viagens/1/directions").contentType("application/json").content(PEDIDO))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(gateway);
    }
    @Test void usaIdentidadeAutenticadaENaoPermiteCache() throws Exception {
        when(gateway.navegar(1L,"uid",0,1,2,MapboxGateway.Tentativa.RAIO))
            .thenReturn(new MapboxGateway.Resultado("LOCAL","Limite",0,3L,90,null));
        try(var ignored=firebase("valido","uid")){
            mvc.perform(post("/viagens/1/directions").param("uid","outro").header("Authorization","Bearer valido")
                .contentType("application/json").content(PEDIDO))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("Retry-After","90")).andExpect(jsonPath("$.estado").value("LOCAL"))
                .andExpect(jsonPath("$.consultasDirections").value(3));
        }
        verify(gateway).navegar(1L,"uid",0,1,2,MapboxGateway.Tentativa.RAIO);
    }
    @Test void acessoNegadoEEntradaInvalidaNaoVazamDados() throws Exception {
        when(gateway.navegar(1L,"uid",0,1,2,MapboxGateway.Tentativa.RAIO)).thenThrow(new AccessDeniedException("Sem acesso"));
        try(var ignored=firebase("valido","uid")){
            mvc.perform(post("/viagens/1/directions").header("Authorization","Bearer valido").contentType("application/json").content(PEDIDO))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.dados").doesNotExist());
            mvc.perform(post("/viagens/1/directions").header("Authorization","Bearer valido").contentType("application/json")
                .content("{\"revisao\":-1,\"inicio\":0,\"fim\":2,\"tentativa\":\"RAIO\"}"))
                .andExpect(status().isBadRequest());
        }
        verify(gateway,times(1)).navegar(1L,"uid",0,1,2,MapboxGateway.Tentativa.RAIO);
        verifyNoMoreInteractions(gateway);
    }
}
