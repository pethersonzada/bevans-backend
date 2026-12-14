package com.bevans.security;
import com.bevans.service.ReservaAtualizacaoService;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.core.context.SecurityContextHolder;

/** The authenticated identity, not a body/header, scopes admission. Never intercept safe termination. */
public class ReservaAtualizacaoFilter extends OncePerRequestFilter {
    private final ReservaAtualizacaoService service;
    public ReservaAtualizacaoFilter(ReservaAtualizacaoService s){service=s;}
    static boolean protegida(String method,String path){
        if(!java.util.Set.of("POST","PUT","DELETE","PATCH").contains(method))return false;
        if(path.equals("/atualizacoes/reserva")||path.matches("/atualizacoes/reserva/[0-9a-fA-F-]{36}(/confirmar)?"))return false;
        if(method.equals("POST")&&(path.equals("/rota/encerrar")||path.matches("/operacoes/VIAGEM/[0-9]+/(concluir-ida|concluir-ida-coletiva|minha/cancelar-presenca)")))return false;
        if(method.equals("PUT")&&(path.matches("/viagens/[0-9]+/cancelamento")||path.matches("/excursoes/[0-9]+/execucoes/[0-9]+/finalizacao")||path.matches("/excursoes/[0-9]+/cancelamento")||path.matches("/operacoes/(VIAGEM|EXCURSAO)/[0-9]+/(passageiros/[0-9]+/estado|minha/estado|paradas/conclusao)")))return false;
        if(method.equals("DELETE")&&path.matches("/operacoes/VIAGEM/[0-9]+/minha/alteracao/[0-9]+"))return false;
        if(method.equals("POST")&&path.equals("/geocoding/search"))return false;
        return true;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException,ServletException{
        var a=SecurityContextHolder.getContext().getAuthentication();
        String path=request.getRequestURI().substring(request.getContextPath().length());
        if(a==null||!a.isAuthenticated()||"anonymousUser".equals(a.getPrincipal())||!protegida(request.getMethod(),path)){
            chain.doFilter(request,response);return;
        }
        ReservaAtualizacaoService.Escrita e;
        try{e=service.entrarEscrita(a.getName());}
        catch(ResponseStatusException ex){HttpErrorWriter.write(request,response,ex.getStatusCode().value(),"Operação ou atualização em andamento. Tente novamente depois.");return;}
        catch(RuntimeException ex){HttpErrorWriter.write(request,response,503,"Não foi possível verificar a reserva operacional.");return;}
        try{chain.doFilter(request,response);}
        finally{
            if(e!=null){
                // Async mutation paths remain marked until completion. No lock/counter is released early.
                if(request.isAsyncStarted()){
                    var listener=new AsyncListener(){
                        private void liberar(){try{service.sairEscrita(e);}catch(RuntimeException ignored){}}
                        public void onComplete(AsyncEvent event){liberar();}
                        public void onTimeout(AsyncEvent event){} // terminal completion or expiry
                        public void onError(AsyncEvent event){}
                        public void onStartAsync(AsyncEvent event){event.getAsyncContext().addListener(this);}
                    };
                    try{request.getAsyncContext().addListener(listener);}catch(IllegalStateException ignored){} // expiry remains conservative
                }else try{service.sairEscrita(e);}catch(RuntimeException ignored){} // bounded expiry
            }
        }
    }
}
