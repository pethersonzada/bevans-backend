package com.bevans.service;

import com.bevans.dto.PosicaoRequest;
import com.bevans.model.*;
import com.bevans.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PosicaoGpsEscoposTest {
    @Test void mesmoIdNumericoNaoCompartilhaAncoraCandidatoFrequenciaOuEventos(){
        long id=42L;
        Instant inicio=Instant.parse("2026-12-04T12:00:00Z");
        Clock clock=mock(Clock.class);
        when(clock.instant()).thenReturn(inicio);
        var usuario=new Usuario();ReflectionTestUtils.setField(usuario,"id",7L);
        usuario.setTipo("MOTORISTA");
        var usuarios=mock(UsuarioRepository.class);
        when(usuarios.findByFirebaseUid("dono")).thenReturn(Optional.of(usuario));
        var e=mock(Excursao.class);when(e.getOrganizador()).thenReturn(usuario);
        when(e.getEstado()).thenReturn(EstadoExcursao.PUBLICADA);
        var x=mock(ExecucaoExcursao.class);when(x.getId()).thenReturn(id);
        when(x.getExcursao()).thenReturn(e);when(x.getEstado()).thenReturn(EstadoExecucaoExcursao.EM_ANDAMENTO);
        when(x.getIniciadaEm()).thenReturn(inicio);
        var turma=mock(Turma.class);when(turma.getMotorista()).thenReturn(usuario);
        var v=mock(Viagem.class);when(v.getId()).thenReturn(id);
        when(v.getTurma()).thenReturn(turma);when(v.getStatus()).thenReturn("EM_ANDAMENTO");
        when(v.getIniciadaEm()).thenReturn(inicio);
        var execucoes=mock(ExecucaoExcursaoRepository.class);when(execucoes.findById(id)).thenReturn(Optional.of(x));
        var viagens=mock(ViagemRepository.class);when(viagens.findById(id)).thenReturn(Optional.of(v));
        var posicoesExcursao=mock(PosicaoExecucaoExcursaoRepository.class);
        var posicoesViagem=mock(PosicaoViagemRepository.class);
        var ancoraExcursao=new PosicaoExecucaoExcursao();var ancoraViagem=new PosicaoViagem();
        when(posicoesExcursao.findById(id)).thenReturn(Optional.of(ancoraExcursao));
        when(posicoesViagem.findById(id)).thenReturn(Optional.of(ancoraViagem));
        var em=mock(EntityManager.class);
        var eventos=mock(ApplicationEventPublisher.class);
        var excursao=new PosicaoExcursaoService(execucoes,usuarios,mock(CredencialInscricaoExcursaoRepository.class),
                mock(InscricaoExcursaoRepository.class),mock(RegistroOperacionalRepository.class),
                mock(OperacaoViagemRepository.class),posicoesExcursao,em,clock);
        var privada=new PosicaoViagemService(viagens,usuarios,mock(AlunoTurmaRepository.class),posicoesViagem,em,clock);
        ReflectionTestUtils.setField(excursao,"eventos",eventos);
        ReflectionTestUtils.setField(privada,"eventos",eventos);
        var a=new PosicaoRequest("a",-8.1,-35.1,inicio,5.0,null);
        excursao.enviar(id,"dono",a);privada.enviar(id,"dono",a);
        when(clock.instant()).thenReturn(inicio.plusSeconds(31));
        var candidato=new PosicaoRequest("candidato",-8.0,-35.1,clock.instant(),5.0,null);
        assertEquals(422,assertThrows(ResponseStatusException.class,()->excursao.enviar(id,"dono",candidato)).getStatusCode().value());
        when(clock.instant()).thenReturn(inicio.plusSeconds(36));
        var confirmacao=new PosicaoRequest("confirmada",-8.0001,-35.1,clock.instant(),5.0,null);
        assertEquals(422,assertThrows(ResponseStatusException.class,()->privada.enviar(id,"dono",confirmacao)).getStatusCode().value());
        excursao.enviar(id,"dono",confirmacao);
        assertEquals("a",ancoraViagem.getAmostraId());
        assertEquals("confirmada",ancoraExcursao.getAmostraId());
        verify(eventos,times(2)).publishEvent(new EventosDeViagem.Gps(TipoOperacao.EXCURSAO,id));
        verify(eventos,times(1)).publishEvent(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id));
        excursao.encerramento(new EventosDeViagem.Excursao("FINALIZADA",id));
        assertNull(ancoraExcursao.getLatitude());assertEquals(-8.1,ancoraViagem.getLatitude());
        when(clock.instant()).thenReturn(inicio.plusSeconds(41));
        privada.enviar(id,"dono",new PosicaoRequest("privada",-8.0002,-35.1,clock.instant(),5.0,null));
        assertEquals("privada",ancoraViagem.getAmostraId());assertNull(ancoraExcursao.getLatitude());
        verify(eventos,times(2)).publishEvent(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id));
    }
}
