package com.bevans.service;

import com.bevans.model.Notificacao;
import com.bevans.model.Usuario;
import com.bevans.repository.NotificacaoRepository;
import com.bevans.repository.UsuarioRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificacaoLocalizacaoTest {
    private final NotificacaoRepository notificacoes=mock(NotificacaoRepository.class);
    private final UsuarioRepository usuarios=mock(UsuarioRepository.class);
    private final NotificacaoService service=new NotificacaoService(notificacoes,null,null,null,usuarios,null,null,null,null,null,null,null,null);
    private void conta(String uid,Long id){
        var usuario=new Usuario();usuario.setId(id);
        when(usuarios.findByFirebaseUid(uid)).thenReturn(Optional.of(usuario));
    }

    @Test void localizaAvisoAntigoSemListarPaginas(){
        conta("dono",1L);
        var aviso=new Notificacao();aviso.id=7L;aviso.usuarioId=1L;aviso.tipo="NOVA_SOLICITACAO";
        aviso.contextoTipo="TURMA";aviso.contextoId=3L;aviso.titulo="Aviso";aviso.mensagem="Mensagem";aviso.criadaEm=Instant.EPOCH;
        when(notificacoes.findByIdAndUsuarioIdAndOcultadaEmIsNull(7L,1L)).thenReturn(Optional.of(aviso));
        when(notificacoes.countByUsuarioIdAndOcultadaEmIsNullAndIdGreaterThan(1L,7L)).thenReturn(2041L);
        var resultado=service.localizar("dono",7L);
        assertEquals(7L,resultado.aviso().id());
        assertEquals(102,resultado.pagina());
        verify(notificacoes).findByIdAndUsuarioIdAndOcultadaEmIsNull(7L,1L);
        verify(notificacoes).countByUsuarioIdAndOcultadaEmIsNullAndIdGreaterThan(1L,7L);
        verifyNoMoreInteractions(notificacoes);
    }

    @Test void ausenteAlheioOuOcultadoNaoRevelaAvisoNemPosicao(){
        conta("outra",2L);conta("dono",1L);
        for(var uid:java.util.List.of("outra","dono")){
            var erro=assertThrows(ResponseStatusException.class,()->service.localizar(uid,7L));
            assertEquals(HttpStatus.NOT_FOUND,erro.getStatusCode());
        }
        verify(notificacoes).findByIdAndUsuarioIdAndOcultadaEmIsNull(7L,2L);
        verify(notificacoes).findByIdAndUsuarioIdAndOcultadaEmIsNull(7L,1L);
        verifyNoMoreInteractions(notificacoes);
    }

    @Test void idInvalidoNaoConsultaBanco(){
        assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->service.localizar("dono",0L)).getStatusCode());
        verifyNoInteractions(notificacoes,usuarios);
    }
}
