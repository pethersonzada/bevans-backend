package com.bevans.security;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
class LimiteIdentidadeTest {
    @Test void trocaDeIpNaoContornaLimiteEOutrasIdentidadesContinuam() throws Exception{
        var filtro=new LimiteIdentidadeFilter(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"),ZoneOffset.UTC));
        try{
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(java.util.UUID.randomUUID().toString(),null,List.of()));
            for(int i=0;i<11;i++){
                var r=new MockHttpServletRequest("POST","/turmas/entrar/5");r.setRemoteAddr("198.51.100."+i);
                var s=new MockHttpServletResponse();filtro.doFilter(r,s,(x,y)->{});
                assertEquals(i==10?429:200,s.getStatus());if(i==10)assertEquals("60",s.getHeader("Retry-After"));
            }
            for(String uri:List.of("/auth/login","/responsaveis/vinculos","/viagens/5/directions")){
                var s=new MockHttpServletResponse();filtro.doFilter(new MockHttpServletRequest("POST",uri),s,(x,y)->{});assertEquals(200,s.getStatus());
            }
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(java.util.UUID.randomUUID().toString(),null,List.of()));
            var s=new MockHttpServletResponse();filtro.doFilter(new MockHttpServletRequest("POST","/turmas/entrar/5"),s,(x,y)->{});assertEquals(200,s.getStatus());
        }finally{SecurityContextHolder.clearContext();}
    }
}
