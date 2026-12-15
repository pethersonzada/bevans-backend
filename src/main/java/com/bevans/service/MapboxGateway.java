package com.bevans.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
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

/** Navegação autorizada com cache local e coordenação distribuída. */
@Service
public class MapboxGateway {
    static final Duration TIMEOUT_MAPBOX=Duration.ofSeconds(8);
    private final OperacaoService operacoes;
    private final OrcamentoMatrizViaria orcamento;
    private final HttpClient http;
    private final Clock clock;
    private final NavigationRouteCache cache;
    private final NavigationRouteCache cacheExcursao;
    private final NavigationDistributedLease leaseExcursao;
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
        this.operacoes=operacoes;this.orcamento=orcamento;this.habilitado=habilitado;this.token=token.trim();this.http=http;this.clock=clock;this.cache=new NavigationRouteCache(clock);this.lease=lease;this.cacheExcursao=new NavigationRouteCache(clock);this.leaseExcursao=lease==null?null:lease.paraExcursao();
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
            !coords.isArray()||coords.size()<2||!legs.isArray()||legs.size()!=quantidade-1)return false;
        for(var c:coords)if(!coordenadaValida(c))return false;
        for(var p:dados.path("waypoints"))if(!coordenadaValida(p.path("location")))return false;
        for(var leg:legs){
            var d=leg.path("duration");
            if(!d.isNumber()||!Double.isFinite(d.asDouble())||d.asDouble()<0)return false;
        }
        // Mesmo contrato geométrico do parser do cliente. Não cachear uma rota
        // que será recusada pela continuidade das pernas ou dos waypoints.
        var pontos=dados.path("waypoints");
        boolean passosCompletos=true;
        for(var leg:legs){
            var steps=leg.path("steps");
            if(!steps.isMissingNode()&&!steps.isNull()&&!steps.isArray())return false;
            if(!steps.isArray()||steps.isEmpty())passosCompletos=false;
            for(var step:steps){
                if(!step.isObject())return false;
                var trecho=step.path("geometry").path("coordinates");
                if(!trecho.isArray()||trecho.isEmpty())passosCompletos=false;
                else for(var c:trecho)if(!coordenadaValida(c))passosCompletos=false;
            }
        }
        if(passosCompletos){
            JsonNode anterior=legs.path(0).path("steps").path(0).path("geometry").path("coordinates").path(0);
            if(distancia(anterior,pontos.path(0).path("location"))>4)return false;
            for(int i=0;i<legs.size();i++){
                for(var step:legs.path(i).path("steps")){
                    var trecho=step.path("geometry").path("coordinates");
                    if(distancia(anterior,trecho.path(0))>3)return false;
                    anterior=trecho.path(trecho.size()-1);
                }
                if(distancia(anterior,pontos.path(i+1).path("location"))>4)return false;
            }
        }else{
            int cursor=0,ultimo=coords.size()-1;
            if(distancia(coords.path(0),pontos.path(0).path("location"))>8)return false;
            for(int i=0;i<legs.size();i++){
                var alvo=pontos.path(i+1).path("location");
                int limite=ultimo;
                if(i!=legs.size()-1){
                    double melhor=Double.POSITIVE_INFINITY;
                    for(int j=cursor;j<=ultimo;j++){
                        double metros=distancia(coords.path(j),alvo);
                        if(metros<melhor){melhor=metros;limite=j;}
                        if(metros==0)break;
                    }
                }
                if(distancia(coords.path(limite),alvo)>8)return false;
                cursor=limite;
            }
        }
        return true;
    }
    private static double distancia(JsonNode a,JsonNode b){
        if(!coordenadaValida(a)||!coordenadaValida(b))return Double.POSITIVE_INFINITY;
        double lat1=Math.toRadians(a.path(1).asDouble()),lat2=Math.toRadians(b.path(1).asDouble());
        double dlat=lat2-lat1,dlon=Math.toRadians(b.path(0).asDouble()-a.path(0).asDouble());
        double h=Math.pow(Math.sin(dlat/2),2)+Math.cos(lat1)*Math.cos(lat2)*Math.pow(Math.sin(dlon/2),2);
        return 2*6371000*Math.asin(Math.sqrt(Math.max(0,Math.min(1,h))));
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
            var resultado=navegarPreparado(viagem,revisao,inicio,fim,tentativa,origem,requestId,p,cache,lease,
                ()->operacoes.reservarMapboxPreparado(viagem,uid,revisao,p),
                ()->orcamento.devolverTokenNavegacao(viagem),()->{});
            // Cache interno preserva proveniência mesmo quando preenchido por
            // cliente legado; somente o envelope legado omite os campos novos.
            return legado?new Resultado(resultado.estado(),resultado.codigo(),resultado.revisao(),resultado.consultasDirections(),
                resultado.retryAfterSegundos(),resultado.dados()):resultado;
        }catch(OrcamentoMatrizViaria.Indisponivel ex){return local(ex.codigo(),revisao,null,ex.espera());}
        catch(org.springframework.dao.DataAccessException ex){return local("ContadorIndisponivel",revisao,null,30);}
    }
    /** Execução de excursão tem revisão, cache, recibos e bucket próprios; só a cota global e o HTTP são comuns. */
    public Resultado navegarExcursao(Long excursao,Long execucao,String uid,long revisao,int inicio,int fim,Tentativa tentativa,
            UUID requestId,ExcursaoDirectionsService fonte){
        if(requestId==null||tentativa==null)throw new IllegalArgumentException("Informe a identidade e tentativa.");
        try{
            var p=fonte.preparar(excursao,execucao,uid,revisao,inicio,fim,habilitado&&!token.isBlank()&&leaseExcursao!=null&&leaseExcursao.habilitado());
            if(p.isEmpty())return local("SemGps",revisao,null,0);
            return navegarPreparado(execucao,revisao,inicio,fim,tentativa,null,requestId,p.get(),cacheExcursao,leaseExcursao,
                ()->fonte.reservar(excursao,execucao,uid,revisao,inicio,fim,p.get()),
                ()->orcamento.devolverTokenNavegacaoExcursao(execucao),
                ()->fonte.revalidar(excursao,execucao,uid,revisao));
        }catch(OrcamentoMatrizViaria.Indisponivel ex){return local(ex.codigo(),revisao,null,ex.espera());}
        catch(org.springframework.dao.DataAccessException ex){return local("ContadorIndisponivel",revisao,null,30);}
    }

    private Resultado navegarPreparado(Long viagem,long revisao,int inicio,int fim,Tentativa tentativa,
            MapboxGatewayController.Origem origem,UUID requestId,OperacaoService.PreparacaoMapbox p,
            NavigationRouteCache cache,NavigationDistributedLease lease,
            Supplier<OperacaoService.ReservaMapbox> reservar,Runnable devolver,Runnable revalidar){
            var fingerprint=NavigationDistributedLease.fingerprint(viagem,revisao,inicio,fim,tentativa,origem);
            if((lease!=null&&!lease.registrarIdentidade(viagem,requestId,fingerprint)) ||
                !cache.registrarIdentidade(viagem,requestId,fingerprint))
                return local("RequestIdConflitante",revisao,null,15);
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
                        var aquisicao=lease.adquirir(viagem,requestId,fingerprint);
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
                            return reservar.get();
                        },devolver);
                    // Se a posse expirou, a resposta não pode contaminar cache.
                    if(lease!=null&&!lease.vigente(ticket))return local("ReplayIndisponivel",revisao,null,15);
                    // Após reserva, a tentativa pode ter sido cobrada mesmo sem
                    // resposta viária. Conservar o recibo durante a janela de replay.
                    // Recusa antes de reserva (sem cota/sem vaga) pode repetir.
                    removerRecibo=r.consultasDirections()==null;
                    r=metadados(r,p,"VIARIA".equals(r.estado())?"MAPBOX":null,false);
                    revalidar.run();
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
            revalidar.run();
            return resultado;
    }
    private Resultado metadados(Resultado r,OperacaoService.PreparacaoMapbox p,String fonte,boolean legado){
        var ponto=p.pontos().getFirst();
        var efetiva=!legado&&"VIARIA".equals(r.estado())?new OrigemEfetiva(ponto.latitude(),ponto.longitude(),p.precisao(),p.heading()):null;
        return new Resultado(r.estado(),r.codigo(),r.revisao(),r.consultasDirections(),r.retryAfterSegundos(),r.dados(),
            legado?null:p.origemUsada(),legado?null:p.motivoFallback(),legado?null:fonte,efetiva);
    }
    private Resultado executar(Long viagem,long revisao,Tentativa tentativa,Integer heading,
            Supplier<OperacaoService.ReservaMapbox> reservar){
        return executar(viagem,revisao,tentativa,heading,reservar,()->orcamento.devolverTokenNavegacao(viagem));
    }
    private Resultado executar(Long viagem,long revisao,Tentativa tentativa,Integer heading,
            Supplier<OperacaoService.ReservaMapbox> reservar,Runnable devolver){
        try{
            if(!vagas.tryAcquire(500,TimeUnit.MILLISECONDS))return emCurso(revisao);
            try{
                var reserva=reservar.get();
                return enviar(viagem,revisao,reserva,heading,raioEfetivo(tentativa,reserva.origemGps(),reserva.precisao()),devolver);
            }finally{
                vagas.release();
            }
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();return local("Cancelada",revisao,null,15);
        }
    }
    private Resultado enviar(Long viagem,long revisao,OperacaoService.ReservaMapbox reserva,Integer heading,Integer raio,Runnable devolver){
        try{
            var coords=new StringJoiner(";");
            for(var p:reserva.pontos())coords.add(p.longitude()+","+p.latitude());
            String url="https://api.mapbox.com/directions/v5/mapbox/driving/"+coords+
                "?geometries=geojson&overview=full&steps=true&language=pt-BR&continue_straight=false";
            if(raio!=null)url+="&radiuses="+raio+";unlimited".repeat(reserva.pontos().size()-1);
            if(heading!=null&&raio!=null)url+="&bearings="+heading+",45"+";".repeat(reserva.pontos().size()-1);
            url+="&access_token="+URLEncoder.encode(token,StandardCharsets.UTF_8);
            var req=HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT_MAPBOX).GET().build();
            var futuro=http.sendAsync(req,HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> resp;
            try{resp=futuro.get(TIMEOUT_MAPBOX.toMillis(),TimeUnit.MILLISECONDS);}
            finally{if(!futuro.isDone())futuro.cancel(true);}
            if(resp.statusCode()==429){
                orcamento.suspender("DIRECTIONS",resp.headers().firstValue("Retry-After").orElse(""));
                return local("Limite",revisao,reserva.consultas(),Math.max(15,orcamento.segundosSuspensao("DIRECTIONS")));
            }
            if(resp.statusCode()==401||resp.statusCode()==403)return local("SemAcesso",revisao,reserva.consultas(),60);
            if(resp.statusCode()>=500){
                devolver.run();
                return local("Servidor",revisao,reserva.consultas(),30);
            }
            var dados=json.readTree(resp.body());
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
            if(causa instanceof java.util.concurrent.TimeoutException||causa instanceof HttpTimeoutException)
                devolver.run();
            return local("Rede",revisao,reserva.consultas(),30);
        }
    }
}
