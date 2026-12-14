package com.bevans.security;
import com.bevans.controller.*;
import com.bevans.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@WebMvcTest(controllers={NotificacaoController.class,DispositivoNotificacaoController.class,NotificacaoInscricaoController.class,CancelamentoViagemController.class})
@Import({SecurityConfig.class,AccessPolicy.class})
class NotificacaoHttpTest extends BaseAutorizacaoHttpTest {
    @MockitoBean NotificacaoService service;@MockitoBean DispositivoNotificacaoService dispositivos;@MockitoBean NotificacaoInscricaoService inscricoes;
    @MockitoBean CancelamentoViagemService cancelamento;
    @Test void feedExigeFirebaseELeituraNaoAceitaDestinatarioDoBody()throws Exception{
        mvc.perform(get("/notificacoes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/notificacoes").header("X-Inscricao","qualquer")).andExpect(status().isUnauthorized());
        try(var ignored=firebase("valido","dono")){
            mvc.perform(put("/notificacoes/9/leitura").header("Authorization","Bearer valido").contentType("application/json").content("{\"usuarioId\":100}")) .andExpect(status().isOk());
        }verify(service).ler("dono",9L);
    }
    @Test void localizacaoExigeFirebaseEUsaSomenteIdentidadeDaSessao()throws Exception{
        mvc.perform(get("/notificacoes").param("localizarId","9")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        var aviso=new com.bevans.dto.NotificacaoDTO(9L,"NOVA_SOLICITACAO","TURMA",2L,"Aviso","Mensagem",java.time.Instant.EPOCH,null);
        when(service.localizar("dono",9L)).thenReturn(new com.bevans.dto.NotificacaoDTO.Localizacao(aviso,3));
        when(service.localizar("dono",10L)).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        try(var ignored=firebase("valido","dono")){
            mvc.perform(get("/notificacoes").param("localizarId","9").param("usuarioId","100").header("Authorization","Bearer valido"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.aviso.id").value(9)).andExpect(jsonPath("$.pagina").value(3));
            mvc.perform(get("/notificacoes").param("localizarId","10").header("Authorization","Bearer valido"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.aviso").doesNotExist());
        }
        verify(service).localizar("dono",9L);
        verify(service).localizar("dono",10L);
        verifyNoMoreInteractions(service);
    }
    @Test void limparExigeFirebaseEUsaSomenteIdentidadeDaSessao()throws Exception{
        mvc.perform(delete("/notificacoes")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/notificacoes").header("X-Inscricao","qualquer")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        try(var ignored=firebase("valido","dono")){
            mvc.perform(delete("/notificacoes").header("Authorization","Bearer valido")
                .param("usuarioId","100").contentType("application/json").content("{\"usuarioId\":100}"))
                .andExpect(status().isNoContent());
        }
        verify(service).limpar("dono");
    }
    @Test void feedWebUsaCredencialIndividualENaoAbreOutrosRecursos()throws Exception{
        mvc.perform(get("/publico/excursoes/inscricao/notificacoes").header("X-Inscricao","individual")).andExpect(status().isOk());
        verify(inscricoes).listar("individual",0,20);
        mvc.perform(get("/publico/excursoes/inscricao/notificacoes/dispositivos")).andExpect(status().isUnauthorized());
    }
    @Test void cancelamentoAutenticadoEncaminhaIdentidadeDaSessao()throws Exception{
        mvc.perform(put("/viagens/9/cancelamento")).andExpect(status().isUnauthorized());
        try(var ignored=firebase("valido","motorista")){mvc.perform(put("/viagens/9/cancelamento").header("Authorization","Bearer valido")).andExpect(status().isOk());}
        verify(cancelamento).cancelar(9L,"motorista");
    }
}
