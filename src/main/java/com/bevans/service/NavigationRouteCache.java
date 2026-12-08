package com.bevans.service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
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
    private static final int MAX_SEGUIDORES_POR_CHAVE=4;
    private static final int MAX_SEGUIDORES=16;
    private static final long TTL=300;
    private final Clock clock;
    private record Entrada(MapboxGateway.Resultado resultado,Instant vence){}
    record Chave(Long viagem,long revisao,int inicio,int fim,long x,long y,int setor,
        MapboxGateway.Tentativa tentativa,Integer raio){}
    private record ChavePedido(Long viagem,UUID requestId){}
    private record Pedido(ChavePedido chave,long revisao,int inicio,int fim,MapboxGateway.Tentativa tentativa,Integer raio,
        OperacaoService.CoordenadaMapbox origem){}
    private final Map<Chave,Entrada> espacial=new LinkedHashMap<>(16,0.75f,true);
    private final Map<Pedido,Entrada> respostas=new LinkedHashMap<>();
    private final Map<Pedido,CompletableFuture<MapboxGateway.Resultado>> emCurso=new LinkedHashMap<>();
    private final Map<ChavePedido,Integer> seguidoresPorChave=new HashMap<>();
    private record Identidade(String fingerprint,Instant vence){}
    private final Map<ChavePedido,Identidade> identidades=new LinkedHashMap<>();
    private int seguidores;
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
        identidades.values().removeIf(e->!agora.isBefore(e.vence()));
    }
    synchronized boolean registrarIdentidade(Long viagem,UUID id,String fingerprint){
        if(id==null)return true;
        limpar();
        var chave=new ChavePedido(viagem,id);
        var anterior=identidades.get(chave);
        if(anterior!=null)return anterior.fingerprint().equals(fingerprint);
        identidades.put(chave,new Identidade(fingerprint,clock.instant().plusSeconds(TTL)));
        while(identidades.size()>4096)identidades.remove(identidades.keySet().iterator().next());
        return true;
    }
    synchronized MapboxGateway.Resultado obter(Chave chave,OperacaoService.CoordenadaMapbox origem){
        limpar();
        espacial.keySet().removeIf(k->k.viagem().equals(chave.viagem())&&k.revisao()!=chave.revisao());
        var e=espacial.get(chave);
        if(e==null||e.resultado().origemEfetiva()==null)return null;
        // Uma célula de 30 m pode conter origens em vias distintas. Não prometer
        // aderência viária a partir da célula; limitar o reaproveitamento espacial.
        var anterior=e.resultado().origemEfetiva();
        double dLat=Math.toRadians(origem.latitude()-anterior.latitude());
        double dLon=Math.toRadians(origem.longitude()-anterior.longitude());
        double h=Math.pow(Math.sin(dLat/2),2)+Math.cos(Math.toRadians(origem.latitude()))*
            Math.cos(Math.toRadians(anterior.latitude()))*Math.pow(Math.sin(dLon/2),2);
        double metros=2*6371000*Math.asin(Math.min(1,Math.sqrt(h)));
        return metros<=12?e.resultado():null;
    }
    synchronized void guardar(Chave chave,MapboxGateway.Resultado r){
        if(!"VIARIA".equals(r.estado()))return;
        limpar();
        espacial.put(chave,new Entrada(r,clock.instant().plusSeconds(TTL)));
        while(espacial.size()>MAX)espacial.remove(espacial.keySet().iterator().next());
    }
    MapboxGateway.Resultado singleFlight(Long viagem,UUID id,long revisao,Supplier<MapboxGateway.Resultado> tarefa){
        return singleFlight(new Pedido(new ChavePedido(viagem,id),revisao,0,0,null,null,null),tarefa);
    }
    MapboxGateway.Resultado singleFlight(Chave rota,UUID id,OperacaoService.CoordenadaMapbox origem,Supplier<MapboxGateway.Resultado> tarefa){
        var chave=new ChavePedido(rota.viagem(),id);
        return singleFlight(new Pedido(chave,rota.revisao(),rota.inicio(),rota.fim(),rota.tentativa(),rota.raio(),origem),tarefa);
    }
    private MapboxGateway.Resultado singleFlight(Pedido pedido,Supplier<MapboxGateway.Resultado> tarefa){
        var chave=pedido.chave();
        if(chave.requestId()==null)return tarefa.get();
        long revisao=pedido.revisao();
        CompletableFuture<MapboxGateway.Resultado> futuro;
        boolean lider;
        synchronized(this){
            limpar();
            var e=respostas.get(pedido);
            if(e!=null&&e.resultado().revisao()==revisao)return e.resultado();
            var existente=emCurso.get(pedido);
            lider=existente==null;
            if(lider&&emCurso.size()>=MAX_EM_CURSO)return MapboxGateway.emCurso(revisao);
            if(!lider){
                int nestaChave=seguidoresPorChave.getOrDefault(chave,0);
                if(nestaChave>=MAX_SEGUIDORES_POR_CHAVE||seguidores>=MAX_SEGUIDORES)
                    return MapboxGateway.emCurso(revisao);
                seguidoresPorChave.put(chave,nestaChave+1);
                seguidores++;
            }
            futuro=lider?new CompletableFuture<>():existente;
            if(lider){
                emCurso.put(pedido,futuro);
                futuro.whenComplete((r,erro)->{
                    synchronized(this){
                        if(erro==null&&r!=null&&"VIARIA".equals(r.estado())){
                            respostas.put(pedido,new Entrada(r,clock.instant().plusSeconds(TTL)));
                            if(respostas.size()>MAX)respostas.remove(respostas.keySet().iterator().next());
                        }
                        emCurso.remove(pedido,futuro);
                    }
                });
            }
        }
        if(lider){
            try{futuro.complete(tarefa.get());}
            catch(Throwable erro){futuro.completeExceptionally(erro);}
        }
        try{
            // O prazo pertence ao seguidor. O futuro compartilhado continua com o líder.
            var espera=lider?futuro:futuro.copy().orTimeout(MapboxGateway.TIMEOUT_MAPBOX.plusSeconds(1).toMillis(),TimeUnit.MILLISECONDS);
            return espera.join();
        }
        catch(CompletionException e){
            if(!lider&&e.getCause() instanceof TimeoutException)return MapboxGateway.emCurso(revisao);
            if(e.getCause() instanceof RuntimeException r)throw r;
            if(e.getCause() instanceof Error erro)throw erro;
            throw e;
        }finally{
            if(!lider){
                synchronized(this){
                    seguidoresPorChave.computeIfPresent(chave,(k,n)->n==1?null:n-1);
                    seguidores--;
                }
            }
        }
    }
}
