package com.bevans.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** Cache e single-flight locais à instância. Nunca armazena respostas degradadas. */
final class NavigationRouteCache {
    private static final int MAX=500;
    private static final int MAX_EM_CURSO=64;
    private static final long TTL=300;
    private final Clock clock;
    private record Entrada(MapboxGateway.Resultado resultado,Instant vence){}
    record Chave(Long viagem,long revisao,int inicio,int fim,long x,long y,int setor,
        MapboxGateway.Tentativa tentativa,Integer raio){}
    private record Pedido(Long viagem,UUID requestId){}
    private final Map<Chave,Entrada> espacial=new LinkedHashMap<>(16,0.75f,true);
    private final Map<Pedido,Entrada> respostas=new LinkedHashMap<>();
    private final Map<Pedido,CompletableFuture<MapboxGateway.Resultado>> emCurso=new LinkedHashMap<>();
    NavigationRouteCache(Clock clock){this.clock=clock;}
    static Chave chave(Long viagem,long revisao,int inicio,int fim,OperacaoService.PreparacaoMapbox p,
            MapboxGateway.Tentativa tentativa,Integer raio){
        var origem=p.pontos().getFirst();
        long y=(long)Math.floor(origem.latitude()*111_320/30);
        long x=(long)Math.floor(origem.longitude()*111_320*Math.cos(Math.toRadians(origem.latitude()))/30);
        return new Chave(viagem,revisao,inicio,fim,x,y,p.heading()==null?-1:p.heading()/30,tentativa,raio);
    }
    private void limpar(){
        Instant agora=clock.instant();
        espacial.values().removeIf(e->!agora.isBefore(e.vence()));
        respostas.values().removeIf(e->!agora.isBefore(e.vence()));
    }
    synchronized MapboxGateway.Resultado obter(Chave chave){
        limpar();
        espacial.keySet().removeIf(k->k.viagem().equals(chave.viagem())&&k.revisao()!=chave.revisao());
        var e=espacial.get(chave);
        return e==null?null:e.resultado();
    }
    synchronized void guardar(Chave chave,MapboxGateway.Resultado r){
        if(!"VIARIA".equals(r.estado()))return;
        limpar();
        espacial.put(chave,new Entrada(r,clock.instant().plusSeconds(TTL)));
        while(espacial.size()>MAX)espacial.remove(espacial.keySet().iterator().next());
    }
    MapboxGateway.Resultado singleFlight(Long viagem,UUID id,long revisao,Supplier<MapboxGateway.Resultado> tarefa){
        if(id==null)return tarefa.get();
        var chave=new Pedido(viagem,id);
        CompletableFuture<MapboxGateway.Resultado> futuro;
        boolean lider;
        synchronized(this){
            limpar();
            var e=respostas.get(chave);
            if(e!=null&&e.resultado().revisao()==revisao)return e.resultado();
            var existente=emCurso.get(chave);
            lider=existente==null;
            if(lider&&emCurso.size()>=MAX_EM_CURSO)return MapboxGateway.emCurso(revisao);
            futuro=lider?new CompletableFuture<>():existente;
            if(lider){
                emCurso.put(chave,futuro);
                futuro.whenComplete((r,erro)->{
                    synchronized(this){
                        if(erro==null&&r!=null&&"VIARIA".equals(r.estado())){
                            respostas.put(chave,new Entrada(r,clock.instant().plusSeconds(TTL)));
                            if(respostas.size()>MAX)respostas.remove(respostas.keySet().iterator().next());
                        }
                        emCurso.remove(chave,futuro);
                    }
                });
            }
        }
        if(lider){
            try{futuro.complete(tarefa.get());}
            catch(Throwable erro){futuro.completeExceptionally(erro);}
        }
        // O prazo pertence ao seguidor. O futuro compartilhado continua com o líder.
        var espera=lider?futuro:futuro.copy().orTimeout(MapboxGateway.TIMEOUT_MAPBOX.plusSeconds(1).toMillis(),TimeUnit.MILLISECONDS);
        try{return espera.join();}
        catch(CompletionException e){
            if(!lider&&e.getCause() instanceof TimeoutException)return MapboxGateway.emCurso(revisao);
            if(e.getCause() instanceof RuntimeException r)throw r;
            if(e.getCause() instanceof Error erro)throw erro;
            throw e;
        }
    }
}
