package com.bevans.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.time.Duration;
import java.time.Clock;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.StringJoiner;
import java.util.UUID;
import com.bevans.controller.MapboxGatewayController;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Navegação autorizada com deduplicação e cache local; instância única. */
@Service
public class MapboxGateway {
    static final Duration TIMEOUT_MAPBOX=Duration.ofSeconds(8);
    // Limite de segurança para resposta de até 24 destinos. Não é uma cota de consultas.
    static final int MAX_RESPOSTA_BYTES=8*1024*1024;
    static final int MAX_COORDENADAS=100_000;
    private final OperacaoService operacoes;
    private final OrcamentoMatrizViaria orcamento;
    private final HttpClient http;
    private final Clock clock;
    private final NavigationRouteCache cache;
    private final NavigationDistributedLease lease;
    private final String token;
    private final boolean habilitado;
    private final ObjectMapper json = new ObjectMapper();
    private final Semaphore vagas = new Semaphore(4);
    public enum Tentativa { RAIO, PADRAO }
    public record OrigemEfetiva(double latitude,double longitude,double precisao,Integer heading){
        @Override public String toString(){return "OrigemEfetiva[dados privados]";}
    }
    public record Resultado(String estado,String codigo,long revisao,Long consultasDirections,long retryAfterSegundos,JsonNode dados,
        @JsonInclude(JsonInclude.Include.NON_NULL) String origemUsada,
        @JsonInclude(JsonInclude.Include.NON_NULL) String motivoFallback,
        @JsonInclude(JsonInclude.Include.NON_NULL) String fonte,
        @JsonInclude(JsonInclude.Include.NON_NULL) OrigemEfetiva origemEfetiva) {
        public Resultado(String estado,String codigo,long revisao,Long consultasDirections,long retryAfterSegundos,JsonNode dados){
            this(estado,codigo,revisao,consultasDirections,retryAfterSegundos,dados,null,null,null,null);
        }
        @Override public String toString(){return "ResultadoMapbox[estado="+estado+",codigo="+codigo+"]";}
    }
    @org.springframework.beans.factory.annotation.Autowired
    public MapboxGateway(OperacaoService operacoes,OrcamentoMatrizViaria orcamento,
        @Value("${APP_MAPBOX_NAVIGATION_GATEWAY_ENABLED:false}") boolean habilitado,
        @Value("${APP_MAPBOX_DIRECTIONS_TOKEN:${APP_MAPBOX_MATRIX_TOKEN:}}") String token,Clock clock,NavigationDistributedLease lease){
        this(operacoes,orcamento,habilitado,token,HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build(),clock,lease);
    }
    public MapboxGateway(OperacaoService operacoes,OrcamentoMatrizViaria orcamento,boolean habilitado,String token){
        this(operacoes,orcamento,habilitado,token,HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build(),Clock.systemUTC(),null);
    }
    MapboxGateway(OperacaoService operacoes,OrcamentoMatrizViaria orcamento,boolean habilitado,String token,HttpClient http){
        this(operacoes,orcamento,habilitado,token,http,Clock.systemUTC());
    }
    MapboxGateway(OperacaoService operacoes,OrcamentoMatrizViaria orcamento,boolean habilitado,String token,HttpClient http,Clock clock){
        this(operacoes,orcamento,habilitado,token,http,clock,null);
    }
    MapboxGateway(OperacaoService operacoes,OrcamentoMatrizViaria orcamento,boolean habilitado,String token,HttpClient http,Clock clock,NavigationDistributedLease lease){
        this.operacoes=operacoes;this.orcamento=orcamento;this.habilitado=habilitado;this.token=token.trim();this.http=http;this.clock=clock;this.cache=new NavigationRouteCache(clock);this.lease=lease;
    }
    private static Resultado local(String codigo,long revisao,Long consultas,long espera){
        return new Resultado("LOCAL",codigo,revisao,consultas,espera,null);
    }
    static Resultado emCurso(long revisao){
        return local("EmCurso",revisao,null,15);
    }
    private static Integer raioEfetivo(Tentativa tentativa,boolean origemGps,double precisao){
        if(tentativa!=Tentativa.RAIO)return null;
        return origemGps?Math.max(25,Math.min(100,(int)Math.ceil(precisao*2.2))):6;
    }
    private static boolean coordenadaValida(JsonNode c){
        return c.isArray()&&c.size()==2&&c.get(0).isNumber()&&c.get(1).isNumber()&&
            Double.isFinite(c.get(0).asDouble())&&Double.isFinite(c.get(1).asDouble())&&
            Math.abs(c.get(0).asDouble())<=180&&Math.abs(c.get(1).asDouble())<=90;
    }
    private static boolean geometriaValida(JsonNode dados,int quantidade){
        var rota=dados.path("routes").path(0);
        var coords=rota.path("geometry").path("coordinates");
        var legs=rota.path("legs");
        if(!"LineString".equals(rota.path("geometry").path("type").asText())||
            !coords.isArray()||coords.size()<2||coords.size()>MAX_COORDENADAS||!legs.isArray()||legs.size()!=quantidade-1)return false;
        for(var c:coords)if(!coordenadaValida(c))return false;
        for(var p:dados.path("waypoints"))if(!coordenadaValida(p.path("location")))return false;
        for(var leg:legs){
            var d=leg.path("duration");
            if(!d.isNumber()||!Double.isFinite(d.asDouble())||d.asDouble()<0)return false;
        }
        return true;
    }
    private static final class CorpoExcedido extends RuntimeException {
        CorpoExcedido(){super("Resposta do provedor acima do limite");}
    }
    /** Cancela a assinatura antes de acumular uma resposta excessiva. */
    static HttpResponse.BodySubscriber<String> corpoLimitado(int limite){
        var delegate=HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        return new HttpResponse.BodySubscriber<String>(){
            private Flow.Subscription upstream;
            private long total;
            private boolean terminado;
            @Override public CompletionStage<String> getBody(){return delegate.getBody();}
            @Override public void onSubscribe(Flow.Subscription s){upstream=s;delegate.onSubscribe(s);}
            @Override public void onNext(List<ByteBuffer> buffers){
                if(terminado)return;
                for(var b:buffers)total+=b.remaining();
                if(total>limite){
                    terminado=true;upstream.cancel();delegate.onError(new CorpoExcedido());return;
                }
                delegate.onNext(buffers);
            }
            @Override public void onError(Throwable t){if(!terminado){terminado=true;delegate.onError(t);}}
            @Override public void onComplete(){if(!terminado){terminado=true;delegate.onComplete();}}
        };
    }
    public Resultado navegar(Long viagem,String uid,long revisao,int inicio,int fim,Tentativa tentativa){
        return navegar(viagem,uid,revisao,inicio,fim,tentativa,null,null);
    }
    public Resultado navegar(Long viagem,String uid,long revisao,int inicio,int fim,Tentativa tentativa,
            MapboxGatewayController.Origem origem,UUID requestId){
        if(tentativa==null)throw new IllegalArgumentException("Informe a tentativa.");
        boolean legado=origem==null&&requestId==null;
        boolean ativo=habilitado&&!token.isBlank();
        try{
            var preparado=operacoes.prepararMapbox(viagem,uid,revisao,inicio,fim,ativo,origem);
            if(preparado.isEmpty()){
                if(!legado)return local("SemGps",revisao,null,0);
                // Sem origem cacheável, a reserva legada revalida autorização e GPS.
                return executar(viagem,revisao,tentativa,null,
                    ()->operacoes.reservarMapbox(viagem,uid,revisao,inicio,fim,ativo));
            }
            var p=preparado.get();
            var chave=NavigationRouteCache.chave(viagem,revisao,inicio,fim,p,tentativa,
                raioEfetivo(tentativa,true,p.precisao()));
            var pontoOrigem=p.pontos().getFirst();
            var resultado=cache.singleFlight(chave,requestId,pontoOrigem,()->{
                var salvo=cache.obter(chave,pontoOrigem);
                if(salvo!=null)return new Resultado(salvo.estado(),salvo.codigo(),salvo.revisao(),salvo.consultasDirections(),
                    salvo.retryAfterSegundos(),salvo.dados(),salvo.origemUsada(),salvo.motivoFallback(),"CACHE",salvo.origemEfetiva());
                NavigationDistributedLease.Ticket ticket=null;
                boolean removerRecibo=false;
                try{
                    if(lease!=null){
                        var aquisicao=lease.adquirir(viagem,requestId,
                            NavigationDistributedLease.fingerprint(viagem,revisao,inicio,fim,tentativa,requestId,p));
                        if(aquisicao.estado()==NavigationDistributedLease.Estado.EM_CURSO)return emCurso(revisao);
                        if(aquisicao.estado()==NavigationDistributedLease.Estado.REPLAY_INDISPONIVEL)
                            return local("ReplayIndisponivel",revisao,null,15);
                        ticket=aquisicao.ticket();
                    }
                    var ticketAtual=ticket;
                    var r=executar(viagem,revisao,tentativa,p.heading(),
                        ()->{
                            if(lease!=null&&!lease.vigente(ticketAtual))
                                throw new OrcamentoMatrizViaria.Indisponivel("EmCurso",15);
                            return operacoes.reservarMapboxPreparado(viagem,uid,revisao,p);
                        });
                    // Se a posse expirou, a resposta não pode contaminar cache.
                    if(lease!=null&&!lease.vigente(ticket))return local("ReplayIndisponivel",revisao,null,15);
                    removerRecibo=!"VIARIA".equals(r.estado());
                    r=metadados(r,p,"VIARIA".equals(r.estado())?"MAPBOX":null,false);
                    cache.guardar(chave,r);
                    return r;
                }catch(OrcamentoMatrizViaria.Indisponivel ex){
                    removerRecibo=true;
                    return metadados(local(ex.codigo(),revisao,null,ex.espera()),p,null,false);
                }catch(org.springframework.dao.DataAccessException ex){
                    return metadados(local("ContadorIndisponivel",revisao,null,30),p,null,false);
                }finally{
                    if(lease!=null&&ticket!=null)lease.liberar(ticket,removerRecibo);
                }
            });
            // Cache interno preserva proveniência mesmo quando preenchido por
            // cliente legado; somente o envelope legado omite os campos novos.
            return legado?new Resultado(resultado.estado(),resultado.codigo(),resultado.revisao(),resultado.consultasDirections(),
                resultado.retryAfterSegundos(),resultado.dados()):resultado;
        }catch(OrcamentoMatrizViaria.Indisponivel ex){return local(ex.codigo(),revisao,null,ex.espera());}
        catch(org.springframework.dao.DataAccessException ex){return local("ContadorIndisponivel",revisao,null,30);}
    }
    private Resultado metadados(Resultado r,OperacaoService.PreparacaoMapbox p,String fonte,boolean legado){
        var ponto=p.pontos().getFirst();
        var efetiva=!legado&&"VIARIA".equals(r.estado())?new OrigemEfetiva(ponto.latitude(),ponto.longitude(),p.precisao(),p.heading()):null;
        return new Resultado(r.estado(),r.codigo(),r.revisao(),r.consultasDirections(),r.retryAfterSegundos(),r.dados(),
            legado?null:p.origemUsada(),legado?null:p.motivoFallback(),legado?null:fonte,efetiva);
    }
    private Resultado executar(Long viagem,long revisao,Tentativa tentativa,Integer heading,
            Supplier<OperacaoService.ReservaMapbox> reservar){
        try{
            if(!vagas.tryAcquire(500,TimeUnit.MILLISECONDS))return emCurso(revisao);
            try{
                var reserva=reservar.get();
                return enviar(viagem,revisao,reserva,heading,raioEfetivo(tentativa,reserva.origemGps(),reserva.precisao()));
            }finally{
                vagas.release();
            }
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();return local("Cancelada",revisao,null,15);
        }
    }
    private Resultado enviar(Long viagem,long revisao,OperacaoService.ReservaMapbox reserva,Integer heading,Integer raio){
        try{
            var coords=new StringJoiner(";");
            for(var p:reserva.pontos())coords.add(p.longitude()+","+p.latitude());
            String url="https://api.mapbox.com/directions/v5/mapbox/driving/"+coords+
                "?geometries=geojson&overview=full&steps=true&language=pt-BR&continue_straight=false";
            if(raio!=null)url+="&radiuses="+raio+";unlimited".repeat(reserva.pontos().size()-1);
            if(heading!=null)url+="&bearings="+heading+",45"+";".repeat(reserva.pontos().size()-1);
            url+="&access_token="+URLEncoder.encode(token,StandardCharsets.UTF_8);
            var req=HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT_MAPBOX).GET().build();
            var futuro=http.sendAsync(req,info->{
                // Não precisamos do corpo para os códigos com classificação por status.
                int status=info.statusCode();
                if(status==429||status==401||status==403||status>=500)
                    return HttpResponse.BodySubscribers.replacing("");
                return corpoLimitado(MAX_RESPOSTA_BYTES);
            });
            HttpResponse<String> resp;
            try{resp=futuro.get(TIMEOUT_MAPBOX.toMillis(),TimeUnit.MILLISECONDS);}
            finally{if(!futuro.isDone())futuro.cancel(true);}
            if(resp.statusCode()==429){
                orcamento.suspender("DIRECTIONS",resp.headers().firstValue("Retry-After").orElse(""));
                return local("Limite",revisao,reserva.consultas(),Math.max(15,orcamento.segundosSuspensao("DIRECTIONS")));
            }
            if(resp.statusCode()==401||resp.statusCode()==403)return local("SemAcesso",revisao,reserva.consultas(),60);
            if(resp.statusCode()>=500){
                orcamento.devolverTokenNavegacao(viagem);
                return local("Servidor",revisao,reserva.consultas(),30);
            }
            if(resp.body()==null||resp.body().length()>MAX_RESPOSTA_BYTES)
                return local("RespostaInvalida",revisao,reserva.consultas(),30);
            JsonNode dados;
            try{dados=json.readTree(resp.body());}
            catch(com.fasterxml.jackson.core.JsonProcessingException ex){
                return local("RespostaInvalida",revisao,reserva.consultas(),30);
            }
            if(dados==null||!dados.isObject())return local("RespostaInvalida",revisao,reserva.consultas(),30);
            String codigo=dados.path("code").asText();
            if("NoRoute".equals(codigo)||"NoSegment".equals(codigo)||"InvalidInput".equals(codigo))
                return local(codigo,revisao,reserva.consultas(),15);
            if(resp.statusCode()!=200||!"Ok".equals(codigo)||!dados.path("routes").isArray()||
                dados.path("routes").isEmpty()||!dados.path("waypoints").isArray()||
                dados.path("waypoints").size()!=reserva.pontos().size()||!geometriaValida(dados,reserva.pontos().size()))
                return local("RespostaInvalida",revisao,reserva.consultas(),30);
            // Não encaminha mensagens de erro, cabeçalhos, URL ou token do provedor.
            var permitido=json.createObjectNode();
            permitido.put("code","Ok");permitido.set("routes",dados.path("routes"));permitido.set("waypoints",dados.path("waypoints"));
            return new Resultado("VIARIA","Ok",revisao,reserva.consultas(),15,permitido);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return local("Cancelada",revisao,reserva.consultas(),15);}
        catch(Exception ex){
            Throwable causa=ex instanceof java.util.concurrent.ExecutionException?ex.getCause():ex;
            for(Throwable atual=causa;atual!=null;atual=atual.getCause()){
                if(atual instanceof CorpoExcedido)return local("RespostaInvalida",revisao,reserva.consultas(),30);
                if(atual.getCause()==atual)break;
            }
            if(causa instanceof java.util.concurrent.TimeoutException||causa instanceof HttpTimeoutException)
                orcamento.devolverTokenNavegacao(viagem);
            return local("Rede",revisao,reserva.consultas(),30);
        }
    }
}
