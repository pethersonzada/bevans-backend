package com.bevans.service;

import java.net.http.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MapboxGatewayTest {
    final OperacaoService operacoes=mock(OperacaoService.class);
    final OrcamentoMatrizViaria orcamento=mock(OrcamentoMatrizViaria.class);
    final HttpClient http=mock(HttpClient.class);
    final MapboxGateway gateway=new MapboxGateway(operacoes,orcamento,true,"token-sintetico",http);
    private void autorizar(long numero){
        when(operacoes.reservarMapbox(1L,"dono",3,1,2,true)).thenReturn(
            new OperacaoService.ReservaMapbox(3,numero,List.of(
                new OperacaoService.CoordenadaMapbox(-8,-35),
                new OperacaoService.CoordenadaMapbox(-8.1,-35.1),
                new OperacaoService.CoordenadaMapbox(-8.2,-35.2)),5,true));
    }
    @SuppressWarnings("unchecked")
    private void resposta(int status,String body,String espera){
        HttpResponse<String> resp=mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(status);
        when(resp.body()).thenReturn(body);
        when(resp.headers()).thenReturn(HttpHeaders.of(espera==null?java.util.Map.of():
            java.util.Map.of("Retry-After",List.of(espera)),(a,b)->true));
        when(http.sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenReturn(CompletableFuture.completedFuture(resp));
    }
    @Test void tetoESuspensaoNaoEnviamHttp(){
        when(operacoes.reservarMapbox(1L,"dono",3,1,2,true))
            .thenThrow(new OrcamentoMatrizViaria.Indisponivel("Orcamento",0))
            .thenThrow(new OrcamentoMatrizViaria.Indisponivel("Limite",90));
        var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.RAIO);
        assertEquals("LOCAL",r.estado());assertEquals("Orcamento",r.codigo());assertNull(r.dados());
        var s=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.PADRAO);
        assertEquals(90,s.retryAfterSegundos());assertNull(s.dados());
        verifyNoInteractions(http);
    }
    @Test void usuarioNaoAutorizadoNaoConsomeNemAcessaProvedor(){
        when(operacoes.reservarMapbox(1L,"outro",3,1,2,true)).thenThrow(new AccessDeniedException("Acesso negado"));
        assertThrows(AccessDeniedException.class,()->gateway.navegar(1L,"outro",3,1,2,MapboxGateway.Tentativa.PADRAO));
        verifyNoInteractions(http,orcamento);
    }
    @Test void erro429PersisteEsperaENaoRepete(){
        autorizar(4);resposta(429,"resposta privada","90");
        when(orcamento.segundosSuspensao("DIRECTIONS")).thenReturn(90L);
        var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.RAIO);
        assertEquals("LOCAL",r.estado());assertEquals("Limite",r.codigo());assertEquals(4L,r.consultasDirections());
        assertEquals(90,r.retryAfterSegundos());assertNull(r.dados());
        verify(orcamento).suspender("DIRECTIONS","90");
        verify(http,times(1)).sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void fallbackExplicitoExigeNovaReservaSemRetryAutomatico(){
        autorizar(1);resposta(200,"{\"code\":\"NoSegment\",\"message\":\"privado\"}",null);
        var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.RAIO);
        assertEquals("NoSegment",r.codigo());assertNull(r.dados());
        autorizar(2);resposta(200,"{\"code\":\"Ok\",\"routes\":[{\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[-35,-8],[-35.1,-8.1],[-35.2,-8.2]]},\"legs\":[{\"duration\":10},{\"duration\":20}]}],\"waypoints\":[{\"location\":[-35,-8]},{\"location\":[-35.1,-8.1]},{\"location\":[-35.2,-8.2]}],\"message\":\"privado\"}",null);
        var s=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.PADRAO);
        assertEquals("VIARIA",s.estado());assertEquals(2L,s.consultasDirections());
        assertFalse(s.dados().has("message"));assertFalse(s.toString().contains("privado"));
        verify(operacoes,times(2)).reservarMapbox(1L,"dono",3,1,2,true);
        verify(http,times(2)).sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void geometriaIncompletaDegradaSemRetry(){
        autorizar(6);resposta(200,"{\"code\":\"Ok\",\"routes\":[{}],\"waypoints\":[{},{},{}]}",null);
        var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.PADRAO);
        assertEquals("LOCAL",r.estado());assertEquals("RespostaInvalida",r.codigo());assertNull(r.dados());
        verify(http,times(1)).sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
    @Test void jsonQuebradoETipoNaoLinearNaoViramRota(){
        autorizar(6);
        for(String corpo:List.of("{","null","[]",
            "{\"code\":\"Ok\",\"routes\":[{\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[[-35,-8],[-35.1,-8.1],[-35.2,-8.2]]},\"legs\":[{\"duration\":10},{\"duration\":20}]}],\"waypoints\":[{\"location\":[-35,-8]},{\"location\":[-35.1,-8.1]},{\"location\":[-35.2,-8.2]}]}")){
            resposta(200,corpo,null);
            var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.PADRAO);
            assertEquals("RespostaInvalida",r.codigo());assertEquals(6L,r.consultasDirections());assertNull(r.dados());
        }
    }
    @Test void corpoExcessivoCancelaAntesDeAcumular(){
        var s=MapboxGateway.corpoLimitado(4);
        var subscription=mock(java.util.concurrent.Flow.Subscription.class);
        s.onSubscribe(subscription);
        s.onNext(List.of(java.nio.ByteBuffer.wrap(new byte[]{65,66,67})));
        s.onNext(List.of(java.nio.ByteBuffer.wrap(new byte[]{68,69})));
        verify(subscription).cancel();
        assertThrows(java.util.concurrent.CompletionException.class,()->s.getBody().toCompletableFuture().join());
    }
    @Test void corpoDentroDoLimiteConclui(){
        var s=MapboxGateway.corpoLimitado(4);
        var subscription=mock(java.util.concurrent.Flow.Subscription.class);
        s.onSubscribe(subscription);
        s.onNext(List.of(java.nio.ByteBuffer.wrap(new byte[]{65,66,67,68})));
        s.onComplete();
        assertEquals("ABCD",s.getBody().toCompletableFuture().join());
        verify(subscription,never()).cancel();
    }
    @Test void falhaRedeMantemReservaEDegrada(){
        autorizar(5);
        when(http.sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenReturn(CompletableFuture.failedFuture(new java.io.IOException("token-sintetico")));
        var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.PADRAO);
        assertEquals("LOCAL",r.estado());assertEquals(5L,r.consultasDirections());assertNull(r.dados());
        assertFalse(r.toString().contains("token-sintetico"));
    }
    @Test void contadorNormalEBonusContinuamNoContrato(){
        resposta(200,"{\"code\":\"NoSegment\"}",null);
        for(long numero:new long[]{100L,101L,300L}){
            autorizar(numero);
            var r=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.RAIO);
            assertEquals(numero,r.consultasDirections());assertEquals("NoSegment",r.codigo());
        }
        when(operacoes.reservarMapbox(1L,"dono",3,1,2,true))
            .thenThrow(new OrcamentoMatrizViaria.Indisponivel("Orcamento",0));
        var bloqueio=gateway.navegar(1L,"dono",3,1,2,MapboxGateway.Tentativa.RAIO);
        assertEquals("Orcamento",bloqueio.codigo());assertNull(bloqueio.consultasDirections());
        verify(http,times(3)).sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
}
