package com.bevans.service;
import com.bevans.dto.PosicaoDTO;
import com.bevans.dto.RadarViagemDTO;
import com.bevans.model.TipoOperacao;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PosicaoStreamTest {
    private static class Tempo extends Clock {
        Instant agora=Instant.parse("2026-11-13T12:00:00Z");
        public Instant instant(){return agora;}
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId z){return this;}
    }
    private RadarViagemDTO dto(String estado){return RadarViagemDTO.de(new PosicaoDTO(1L,estado,null,null,null,null,null,null,10),null);}
    private PosicaoStreamService direto(PosicaoViagemService gps,Clock clock){return new PosicaoStreamService(gps,clock,Runnable::run,SseEmitter::new);}
    @Test void limitaConexoesEExpiraSemGuardarToken(){
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();var s=direto(gps,clock);
        when(gps.radar(1L,"uid")).thenReturn(dto("SEM_LOCALIZACAO"));
        assertThrows(ResponseStatusException.class,()->s.abrir(1L,"uid",null));
        s.abrir(1L,"uid",clock.instant().plusSeconds(20));s.abrir(1L,"uid",clock.instant().plusSeconds(20));
        assertEquals(429,assertThrows(ResponseStatusException.class,()->s.abrir(1L,"uid",clock.instant().plusSeconds(20))).getStatusCode().value());
        clock.agora=clock.agora.plusSeconds(20);s.atualizar();assertEquals(0,s.quantidade());
    }
    @Test void revalidaPermissaoEPermiteReconectarAposRevogacao(){
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();var s=direto(gps,clock);
        when(gps.radar(1L,"uid")).thenReturn(dto("ATUALIZADA"));s.abrir(1L,"uid",clock.instant().plusSeconds(600));
        when(gps.revalidarRadar(1L,"uid")).thenThrow(new AccessDeniedException("Revogado"));s.atualizar();assertEquals(0,s.quantidade());
        doReturn(dto("DESATUALIZADA")).when(gps).radar(1L,"uid");
        doReturn(false).when(gps).revalidarRadar(1L,"uid");s.abrir(1L,"uid",clock.instant().plusSeconds(600));assertEquals(1,s.quantidade());
        when(gps.radar(1L,"uid")).thenReturn(dto("FINALIZADA"));s.atualizar();assertEquals(0,s.quantidade());
    }
    @Test void consultaLentaDeUmCanalNaoBloqueiaNovaConexao() throws Exception {
        var gps = mock(PosicaoViagemService.class);
        var clock = new Tempo();
        var s = direto(gps,clock);
        var iniciou = new java.util.concurrent.CountDownLatch(1);
        var liberar = new java.util.concurrent.CountDownLatch(1);
        var bloquear = new java.util.concurrent.atomic.AtomicBoolean(false);
        s.abrirContexto("U:lento", clock.instant().plusSeconds(60), () -> {
            if (bloquear.get()) {
                iniciou.countDown();
                try {
                    if (!liberar.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Teste expirou");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            return new PosicaoStreamService.Atualizacao("ATUALIZADA", dto("ATUALIZADA"));
        });
        bloquear.set(true);
        var polling = java.util.concurrent.CompletableFuture.runAsync(s::atualizar);
        try {
            assertTrue(iniciou.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
                s.abrirContexto("U:novo", clock.instant().plusSeconds(60),
                    () -> new PosicaoStreamService.Atualizacao("ATUALIZADA", dto("ATUALIZADA")));
                assertEquals(2, s.quantidade());
            });
        } finally {
            liberar.countDown();
            polling.get(3, java.util.concurrent.TimeUnit.SECONDS);
        }
    }
    @Test void heartbeatNaoConsultaPosicaoEEventoAtingeSomenteViagemCorreta(){
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();
        var emitter=mock(SseEmitter.class);
        var s=new PosicaoStreamService(gps,clock,Runnable::run,ms->emitter);
        when(gps.radar(1L,"a")).thenReturn(dto("SEM_LOCALIZACAO"));
        when(gps.radar(2L,"b")).thenReturn(dto("SEM_LOCALIZACAO"));
        when(gps.revalidarRadar(1L,"a")).thenReturn(true);
        when(gps.revalidarRadar(2L,"b")).thenReturn(true);
        s.abrir(1L,"a",clock.instant().plusSeconds(60));s.abrir(2L,"b",clock.instant().plusSeconds(60));
        clearInvocations(gps);
        s.atualizar();
        verify(gps).revalidarRadar(1L,"a");verify(gps).revalidarRadar(2L,"b");
        verifyNoMoreInteractions(gps);
        clearInvocations(gps);
        s.gpsConfirmado(new EventosDeViagem.Gps(TipoOperacao.EXCURSAO,1L));
        verifyNoInteractions(gps);
        s.gpsConfirmado(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,1L));
        verify(gps).radar(1L,"a");verifyNoMoreInteractions(gps);
        clearInvocations(gps);s.roteiroConfirmado(new EventosDeViagem.Radar(2L));
        verify(gps).radar(2L,"b");verifyNoMoreInteractions(gps);
    }
    @Test void expiraGpsUmaVezEEncerraNoEventoFinal() throws Exception {
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();
        var emitter=mock(SseEmitter.class);
        var s=new PosicaoStreamService(gps,clock,Runnable::run,ms->emitter);
        var p=new PosicaoDTO(1L,"ATUALIZADA",-8.0,-35.0,clock.instant(),clock.instant(),5.0,10.0,10);
        var eta=new com.bevans.dto.EtaIndividualDTO(0,100,10,30,"MEDIA",0,clock.instant(),"EMBARQUE");
        when(gps.radar(1L,"a")).thenReturn(RadarViagemDTO.de(p,eta));
        s.abrir(1L,"a",clock.instant().plusSeconds(60));
        clearInvocations(gps);
        clock.agora=clock.agora.plusSeconds(29);s.expirar();verifyNoInteractions(gps);
        clock.agora=clock.agora.plusSeconds(1);
        when(gps.radar(1L,"a")).thenReturn(dto("DESATUALIZADA"));
        s.expirar();s.expirar();verify(gps,times(1)).radar(1L,"a");
        when(gps.radar(1L,"a")).thenReturn(dto("FINALIZADA"));
        s.cicloConfirmado(new EventosDeViagem.Viagem("CANCELADA",1L));
        assertEquals(0,s.quantidade());verify(emitter).complete();
        var captor=org.mockito.ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(emitter,times(3)).send(captor.capture());
        var stale=captor.getAllValues().get(1).build().stream().map(v->v.getData())
            .filter(RadarViagemDTO.class::isInstance).map(RadarViagemDTO.class::cast).findFirst().orElseThrow();
        assertNull(stale.latitude());assertNull(stale.eta());
    }
    @Test void snapshotAnteriorAoCommitTerminalNaoPublicaCoordenadasAtrasadas() throws Exception {
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();
        var emitter=mock(SseEmitter.class);var s=diretoComEmissor(gps,clock,emitter);
        var iniciou=new java.util.concurrent.CountDownLatch(1);
        var liberar=new java.util.concurrent.CountDownLatch(1);
        var chamadas=new java.util.concurrent.atomic.AtomicInteger();
        var antiga=RadarViagemDTO.de(new PosicaoDTO(1L,"ATUALIZADA",-8.0,-35.0,
            clock.instant(),clock.instant(),5.0,0.0,10),null);
        when(gps.radar(1L,"a")).thenAnswer(inv->{
            int n=chamadas.incrementAndGet();
            if(n==1)return dto("SEM_LOCALIZACAO");
            if(n==2){iniciou.countDown();assertTrue(liberar.await(5,java.util.concurrent.TimeUnit.SECONDS));return antiga;}
            return dto("FINALIZADA");
        });
        s.abrir(1L,"a",clock.instant().plusSeconds(60));
        var pendente=java.util.concurrent.CompletableFuture.runAsync(()->s.gpsConfirmado(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,1L)));
        try{
            assertTrue(iniciou.await(5,java.util.concurrent.TimeUnit.SECONDS));
            s.cicloConfirmado(new EventosDeViagem.Viagem("FINALIZADA",1L));
            s.gpsConfirmado(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,1L));
        }finally{liberar.countDown();}
        pendente.get(5,java.util.concurrent.TimeUnit.SECONDS);
        var captor=org.mockito.ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(emitter,times(2)).send(captor.capture());
        var finalizado=captor.getAllValues().getLast().build().stream().map(v->v.getData())
            .filter(RadarViagemDTO.class::isInstance).map(RadarViagemDTO.class::cast).findFirst().orElseThrow();
        assertEquals("FINALIZADA",finalizado.estado());assertNull(finalizado.latitude());assertEquals(0,s.quantidade());
    }
    private PosicaoStreamService diretoComEmissor(PosicaoViagemService gps,Clock clock,SseEmitter emitter){
        return new PosicaoStreamService(gps,clock,Runnable::run,ms->emitter);
    }
    @Test void contextosCompartilhamLimiteERevalidamCredencialSemGuardarSegredo(){
        var gps=mock(PosicaoViagemService.class);var clock=new Tempo();var s=direto(gps,clock);
        var permitido=new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.function.Supplier<PosicaoStreamService.Atualizacao> consulta=()->{if(!permitido.get())throw new AccessDeniedException("Revogada");return new PosicaoStreamService.Atualizacao("ATUALIZADA",java.util.Map.of("execucaoId",2));};
        s.abrirContexto("C:9",clock.instant().plusSeconds(600),consulta);
        s.abrirContexto("C:9",clock.instant().plusSeconds(600),consulta);
        assertThrows(ResponseStatusException.class,()->s.abrirContexto("C:9",clock.instant().plusSeconds(600),consulta));
        permitido.set(false);s.atualizar();assertEquals(0,s.quantidade());
    }
}
