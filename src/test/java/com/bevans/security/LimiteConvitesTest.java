package com.bevans.security;
import java.time.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class LimiteConvitesTest {
    @Test void limitaMesmoComForwardedForForjadoESemConsumirRotasPrivadas() throws Exception {
        var filtro=new LimiteConvitesFilter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"),ZoneOffset.UTC));var chamadas=new AtomicInteger();
        for(int i=0;i<61;i++){
            var r=new MockHttpServletRequest("GET","/publico/excursoes/convite");r.setRemoteAddr("127.0.0.1");r.addHeader("X-Forwarded-For","cliente-"+i);
            var s=new MockHttpServletResponse();filtro.doFilter(r,s,(a,b)->chamadas.incrementAndGet());
            if(i==60){assertEquals(429,s.getStatus());assertEquals("60",s.getHeader("Retry-After"));}
        }
        assertEquals(60,chamadas.get());
        filtro.doFilter(new MockHttpServletRequest("GET","/excursoes"),new MockHttpServletResponse(),(a,b)->chamadas.incrementAndGet());assertEquals(61,chamadas.get());
    }
    @Test void proxyConfiavelSeparaDoisVisitantesSemAceitarXForwardedFor() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC),
                java.util.Set.of("127.0.0.1"));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 61; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/convite");
            r.setRemoteAddr("127.0.0.1");
            r.addHeader("X-Real-IP", "198.51.100.10");
            r.addHeader("X-Forwarded-For", "203.0.113." + i);
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            if (i == 60) assertEquals(429, s.getStatus());
        }
        for (int i = 0; i < 60; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/convite");
            r.setRemoteAddr("127.0.0.1");
            r.addHeader("X-Real-IP", "198.51.100.11");
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            assertEquals(200, s.getStatus());
        }
        assertEquals(120, chamadas.get());
    }

    @Test void clienteDiretoNaoPodeForjarXRealIp() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC),
                java.util.Set.of("127.0.0.1"));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 61; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/convite");
            r.setRemoteAddr("203.0.113.8");
            r.addHeader("X-Real-IP", "198.51.100." + i);
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            if (i == 60) assertEquals(429, s.getStatus());
        }
        assertEquals(60, chamadas.get());
    }

    @Test void cabecalhoMalformadoOuDuplicadoNaoDivideCota() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC),
                java.util.Set.of("127.0.0.1"));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 61; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/convite");
            r.setRemoteAddr("127.0.0.1");
            r.addHeader("X-Real-IP", "198.51.100." + i + ", 203.0.113.1");
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            if (i == 60) assertEquals(429, s.getStatus());
        }
        assertEquals(60, chamadas.get());
    }

    @Test void consultasNaoConsomemCotaDeOperacoesPadrao() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 60; i++) {
            var p = new MockHttpServletRequest("POST", "/publico/excursoes/inscricoes");
            p.setRemoteAddr("198.51.100.10");
            var s1 = new MockHttpServletResponse();
            filtro.doFilter(p, s1, (a, b) -> chamadas.incrementAndGet());
            assertEquals(200, s1.getStatus());

            var g = new MockHttpServletRequest("GET", "/publico/excursoes/operacao/1/localizacao");
            g.setRemoteAddr("198.51.100.10");
            var s2 = new MockHttpServletResponse();
            filtro.doFilter(g, s2, (a, b) -> chamadas.incrementAndGet());
            assertEquals(200, s2.getStatus());
        }
        var p = new MockHttpServletRequest("POST", "/publico/excursoes/inscricoes");
        p.setRemoteAddr("198.51.100.10");
        var s = new MockHttpServletResponse();
        filtro.doFilter(p, s, (a, b) -> chamadas.incrementAndGet());
        assertEquals(429, s.getStatus());
        assertEquals(120, chamadas.get());
    }

    @Test void consultaDeInscricaoSemBarraFinalNaoEsgotaQuotaDeEscrita() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 60; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/inscricao");
            r.setRemoteAddr("198.51.100.10");
            filtro.doFilter(r, new MockHttpServletResponse(),
                    (a, b) -> chamadas.incrementAndGet());
        }
        for (int i = 0; i < 60; i++) {
            var r = new MockHttpServletRequest("POST", "/publico/excursoes/inscricoes");
            r.setRemoteAddr("198.51.100.10");
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            assertEquals(200, s.getStatus());
        }
        assertEquals(120, chamadas.get());
    }

    @Test void doisCabecalhosXRealIpNaoPermitemTrocarOrigem() throws Exception {
        var filtro = new LimiteConvitesFilter(
                Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC),
                java.util.Set.of("127.0.0.1"));
        var chamadas = new AtomicInteger();
        for (int i = 0; i < 61; i++) {
            var r = new MockHttpServletRequest("GET", "/publico/excursoes/convite");
            r.setRemoteAddr("127.0.0.1");
            r.addHeader("X-Real-IP", "198.51.100.10");
            r.addHeader("X-Real-IP", "198.51.100." + i);
            var s = new MockHttpServletResponse();
            filtro.doFilter(r, s, (a, b) -> chamadas.incrementAndGet());
            if (i == 60) assertEquals(429, s.getStatus());
        }
        assertEquals(60, chamadas.get());
    }

    @Test void proxyConfiavelComIpInvalidoFalhaNaConfiguracao() {
        assertThrows(IllegalArgumentException.class, () -> new LimiteConvitesFilter(
                Clock.systemUTC(), java.util.Set.of("proxy.exemplo.test")));
        assertThrows(IllegalArgumentException.class, () -> new LimiteConvitesFilter(
                Clock.systemUTC(), java.util.Set.of("127.0.0.01")));
    }

    @Test void orcamentosValidosSaoSeparadosPorExcursaoEClasse() throws Exception {
        var filtro=new LimiteConvitesFilter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"),ZoneOffset.UTC),java.util.Set.of(),r->{
            long id=Long.parseLong(r.getHeader("X-Teste-Escopo"));
            return new LimiteConvitesFilter.Escopo(id,r.getRemoteAddr());
        });
        for(int i=0;i<600;i++){
            var r=new MockHttpServletRequest("GET","/publico/excursoes/operacao/1/localizacao");
            r.setRemoteAddr("ip-"+i);r.addHeader("X-Teste-Escopo","1");
            var resposta=new MockHttpServletResponse();filtro.doFilter(r,resposta,(a,b)->{});assertEquals(200,resposta.getStatus());
        }
        for(long id:new long[]{1,2}){
            var r=new MockHttpServletRequest("GET","/publico/excursoes/operacao/1/localizacao");
            r.setRemoteAddr("outra-origem");r.addHeader("X-Teste-Escopo",Long.toString(id));
            var resposta=new MockHttpServletResponse();filtro.doFilter(r,resposta,(a,b)->{});assertEquals(id==1?429:200,resposta.getStatus());
        }
        var r=new MockHttpServletRequest("POST","/publico/excursoes/inscricoes");r.addHeader("X-Teste-Escopo","1");
        var resposta=new MockHttpServletResponse();filtro.doFilter(r,resposta,(a,b)->{});assertEquals(200,resposta.getStatus());
    }

    @Test void protegeCadastroEConvitesSemLimitarGps() throws Exception {
        var filtro=new LimiteConvitesFilter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"),ZoneOffset.UTC));
        for(int i=0;i<31;i++){
            var r=new MockHttpServletRequest("POST","/usuarios/cadastrar");r.setRemoteAddr("203.0.113.8");r.addHeader("X-Real-IP","198.51.100."+i);
            var resposta=new MockHttpServletResponse();filtro.doFilter(r,resposta,(x,y)->{});assertEquals(i==30?429:200,resposta.getStatus());
        }
        for(String uri:java.util.List.of("/auth/login","/turmas/entrar/5","/responsaveis/vinculos")){
            for(int i=0;i<61;i++){
                var r=new MockHttpServletRequest("POST",uri);r.setRemoteAddr("203.0.113.8");
                var resposta=new MockHttpServletResponse();filtro.doFilter(r,resposta,(x,y)->{});assertEquals(i==60?429:200,resposta.getStatus());
            }
        }
        var resposta=new MockHttpServletResponse();filtro.doFilter(new MockHttpServletRequest("PUT","/viagens/5/localizacao"),resposta,(x,y)->{});assertEquals(200,resposta.getStatus());
    }
    @Test void limiteGlobalNaoPodeSerContornadoTrocandoIp() throws Exception {
        var filtro=new LimiteConvitesFilter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"),ZoneOffset.UTC));var chamadas=new AtomicInteger();
        for(int i=0;i<601;i++){
            var r=new MockHttpServletRequest("GET","/publico/excursoes/convite");r.setRemoteAddr("ip-"+i);var s=new MockHttpServletResponse();
            filtro.doFilter(r,s,(a,b)->chamadas.incrementAndGet());if(i==600)assertEquals(429,s.getStatus());
        }
        assertEquals(600,chamadas.get());
    }
}
