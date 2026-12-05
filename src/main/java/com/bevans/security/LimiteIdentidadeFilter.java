package com.bevans.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Não limita GPS, Directions nem outras operações de viagem. */
public class LimiteIdentidadeFilter extends OncePerRequestFilter {
    private static final int MAX_CHAVES=5000;
    private final Clock clock;
    private final Map<String,Integer> tentativas=new HashMap<>();
    private long janela;
    public LimiteIdentidadeFilter(Clock clock){this.clock=clock;janela=clock.millis()/60000;}
    private synchronized boolean admitir(String uid,String classe){
        long atual=clock.millis()/60000;
        if(atual!=janela){tentativas.clear();janela=atual;}
        String chave=classe+"|"+uid;
        int limite=switch(classe){
            case "AUTH_CADASTRO" -> 5;
            case "TURMA_CONVITE","RESPONSAVEL_CONVITE" -> 10;
            default -> 20;
        };
        int n=tentativas.getOrDefault(chave,0);
        if(n>=limite||n==0&&tentativas.size()>=MAX_CHAVES)return false;
        tentativas.put(chave,n+1);return true;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest r){return LimiteConvitesFilter.classeIdentidade(r)==null;}
    @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse s,FilterChain chain)throws ServletException,IOException{
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(auth!=null&&auth.isAuthenticated()&&!(auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
                &&!admitir(auth.getName(),LimiteConvitesFilter.classeIdentidade(r))){
            s.setHeader("Cache-Control","no-store");
            s.setHeader("Retry-After","60");
            HttpErrorWriter.write(r,s,429,"Limite temporário de tentativas. Tente novamente mais tarde.");return;
        }
        chain.doFilter(r,s);
    }
}
