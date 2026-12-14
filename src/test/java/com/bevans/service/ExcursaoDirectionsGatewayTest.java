package com.bevans.service;

import java.net.http.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExcursaoDirectionsGatewayTest {
    final OperacaoService regulares=mock(OperacaoService.class);
    final OrcamentoMatrizViaria orcamento=mock(OrcamentoMatrizViaria.class);
    final ExcursaoDirectionsService fonte=mock(ExcursaoDirectionsService.class);
    final NavigationDistributedLease regular=mock(NavigationDistributedLease.class),excursao=mock(NavigationDistributedLease.class);
    final HttpClient http=mock(HttpClient.class);
    final UUID requestId=UUID.randomUUID();
    final List<OperacaoService.CoordenadaMapbox> pontos=List.of(new OperacaoService.CoordenadaMapbox(-8,-35),new OperacaoService.CoordenadaMapbox(-8.1,-35.1));
    final OperacaoService.PreparacaoMapbox prep=new OperacaoService.PreparacaoMapbox(pontos,5,"TELEMETRIA",null,null);
    MapboxGateway gateway(){
        when(regular.paraExcursao()).thenReturn(excursao);when(excursao.habilitado()).thenReturn(true);
        when(excursao.registrarIdentidade(eq(7L),eq(requestId),anyString())).thenReturn(true);
        when(excursao.adquirir(eq(7L),eq(requestId),anyString())).thenReturn(new NavigationDistributedLease.Aquisicao(NavigationDistributedLease.Estado.ADQUIRIDO,null));
        when(excursao.vigente(any())).thenReturn(true);
        return new MapboxGateway(regulares,orcamento,true,"token-sintetico",http,Clock.systemUTC(),regular);
    }
    @Test void semAcessoNaoUsaProvedorNemOrcamento(){
        var g=gateway();when(fonte.preparar(3L,7L,"outro",0,1,1,true)).thenThrow(new AccessDeniedException("indisponível"));
        assertThrows(AccessDeniedException.class,()->g.navegarExcursao(3L,7L,"outro",0,1,1,MapboxGateway.Tentativa.PADRAO,requestId,fonte));
        verifyNoInteractions(http,orcamento,regulares);
    }
    @Test void semGpsNaoReserva(){
        var g=gateway();when(fonte.preparar(3L,7L,"dono",0,1,1,true)).thenReturn(Optional.empty());
        assertEquals("SemGps",g.navegarExcursao(3L,7L,"dono",0,1,1,MapboxGateway.Tentativa.PADRAO,requestId,fonte).codigo());
        verifyNoInteractions(http,orcamento,regulares);
        verify(fonte,never()).reservar(anyLong(),anyLong(),anyString(),anyLong(),anyInt(),anyInt(),any());
    }
    @Test @SuppressWarnings("unchecked") void cacheNaoRepeteHttpNemReservaERevalida(){
        var g=gateway();when(fonte.preparar(3L,7L,"dono",0,1,1,true)).thenReturn(Optional.of(prep));
        when(fonte.reservar(3L,7L,"dono",0,1,1,prep)).thenReturn(new OperacaoService.ReservaMapbox(0,1,pontos,5,true));
        HttpResponse<String> resp=mock(HttpResponse.class);when(resp.statusCode()).thenReturn(200);
        when(resp.body()).thenReturn("{\"code\":\"Ok\",\"routes\":[{\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[-35,-8],[-35.1,-8.1]]},\"legs\":[{\"duration\":10}]}],\"waypoints\":[{\"location\":[-35,-8]},{\"location\":[-35.1,-8.1]}]}");
        when(http.sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(CompletableFuture.completedFuture(resp));
        assertEquals("VIARIA",g.navegarExcursao(3L,7L,"dono",0,1,1,MapboxGateway.Tentativa.PADRAO,requestId,fonte).estado());
        assertEquals("VIARIA",g.navegarExcursao(3L,7L,"dono",0,1,1,MapboxGateway.Tentativa.PADRAO,requestId,fonte).estado());
        verify(fonte,times(1)).reservar(3L,7L,"dono",0,1,1,prep);
        verify(http,times(1)).sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        verifyNoInteractions(regulares);
        verify(fonte,atLeast(2)).revalidar(3L,7L,"dono",0);
    }
}
