package com.bevans.service;
import com.bevans.model.*;
import com.bevans.dto.*;
import com.bevans.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.context.*;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@Service
public class OperacaoService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private TelemetriaViagemService telemetria;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private PresencaNotificacaoService avisosPresenca;
    private final OperacaoViagemRepository operacoes;private final RegistroOperacionalRepository registros;private final EventoOperacionalRepository eventos;
    private final ViagemRepository viagens;private final ExecucaoExcursaoRepository execucoes;private final TurmaRepository turmas;
    private final ExcursaoRepository excursoes;private final UsuarioRepository usuarios;private final AlunoTurmaRepository vinculos;
    private final RotaPublicaRepository publicas;
    private final PresencaRepository presencas;private final InscricaoExcursaoRepository inscricoes;private final CredencialInscricaoExcursaoRepository credenciais;
    private final ColetaPrivadaService coletas;private final EntityManager em;private final Clock clock;private final ApplicationEventPublisher publisher;
    public OperacaoService(OperacaoViagemRepository o,RegistroOperacionalRepository r,EventoOperacionalRepository e,ViagemRepository v,
            ExecucaoExcursaoRepository x,TurmaRepository t,ExcursaoRepository ex,UsuarioRepository u,AlunoTurmaRepository a,
            RotaPublicaRepository p,PresencaRepository pr,InscricaoExcursaoRepository i,
            CredencialInscricaoExcursaoRepository c,ColetaPrivadaService cp,EntityManager em,Clock clock,ApplicationEventPublisher publisher){
        operacoes=o;registros=r;eventos=e;viagens=v;execucoes=x;turmas=t;excursoes=ex;usuarios=u;vinculos=a;publicas=p;presencas=pr;inscricoes=i;credenciais=c;coletas=cp;this.em=em;this.clock=clock;this.publisher=publisher;
    }
    @org.springframework.beans.factory.annotation.Autowired private ViagemService cicloViagem;
    @org.springframework.beans.factory.annotation.Autowired private PosicaoViagemService gpsViagem;
    @org.springframework.beans.factory.annotation.Autowired private PlanejamentoLogistico planejamento;
    @org.springframework.beans.factory.annotation.Autowired private RoteiroPublicoOperacional roteiroPublico;
    @org.springframework.beans.factory.annotation.Autowired private OrcamentoMatrizViaria orcamentoMapbox;

    record EntradaPlano(List<PontoColetaPrivadaDTO> pontos, OrcamentoMatrizViaria.Modalidade modalidade) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EntradaPlano entradaPlano(Long turma, String sentido, String modalidade, Long publicacao) {
        if (viagens.findFirstByTurmaIdAndStatus(turma, "EM_ANDAMENTO").isPresent())
            throw conflito("Já existe uma rota em andamento exclusivamente para esta turma.");
        if ("PRIVADA".equals(modalidade)) {
            if (coletas.usaParadas(turma, sentido)) return null;
            return new EntradaPlano(coletas.roteiroPartida(turma, sentido, false),
                    OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA);
        }
        if (!"PUBLICA".equals(modalidade) || publicacao == null) return null;
        var rota = publicas.findById(publicacao).orElseThrow(this::naoEncontrado);
        if (!rota.getTurma().getId().equals(turma)) throw conflito("Rota pública de outra turma.");
        if (rota.getModo() == ModoRota.FIXA) return null;
        return new EntradaPlano(roteiroPublico.pontos(rota, LocalDate.now(clock), sentido, true),
                OrcamentoMatrizViaria.Modalidade.PUBLICA_FLEXIVEL);
    }

    @org.springframework.beans.factory.annotation.Autowired private OrdemRoteiroRepository ordens;
    @org.springframework.beans.factory.annotation.Autowired private AlteracaoViagemRepository alteracoes;
    @org.springframework.beans.factory.annotation.Autowired private EnderecoRepository enderecos;
    @org.springframework.beans.factory.annotation.Value("${APP_ALTERACAO_VIAGEM_ATIVA_ENABLED:false}") private boolean alteracaoAtivaHabilitada;
    private static final Set<String> EXTREMOS = Set.of("ORIGEM", "DESTINO");
    private static final ObjectMapper JSON_ORDEM = new ObjectMapper();

    private String escopo(Long turma, String sentido, Long publica) {
        return turma + ":" + sentido + ":" + (publica == null ? "PRIVADA" : "PUBLICA:" + publica);
    }
    private String hojeOrdem() { return LocalDate.now(clock).toString(); }

    private List<String> escolha(String chave) {
        return ordens.findById(chave).map(o -> lerJson(o.getOrdemJson(), new TypeReference<List<String>>() {})).orElse(null);
    }
    private <T> T lerJson(String json, TypeReference<T> tipo) {
        try { return JSON_ORDEM.readValue(json, tipo); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ordem operacional indisponível."); }
    }
    private String jsonOrdem(Object dados) {
        try { return JSON_ORDEM.writeValueAsString(dados); }
        catch (Exception ex) { throw conflito("Não foi possível registrar a ordem."); }
    }
    private void salvarEscolha(String escopo, List<String> ordem) {
        ordens.save(new OrdemRoteiro(escopo, jsonOrdem(ordem)));
    }
    private void apagarEscolha(String escopo) {
        ordens.findById(escopo).ifPresent(ordens::delete);
    }
    private void donoTurma(Turma turma, String uid) {
        var u = usuario(uid);
        if (!"MOTORISTA".equals(u.getTipo()) || !Objects.equals(u.getId(), turma.getMotorista().getId()))
            throw new AccessDeniedException("Turma de outro motorista.");
    }

    private EntradaPlano entradaEditavel(Long turma, String sentido, Long publica) {
        if (!"IDA".equals(sentido) && !"VOLTA".equals(sentido)) throw new IllegalArgumentException("Informe IDA ou VOLTA.");
        var entrada = entradaPlano(turma, sentido, publica == null ? "PRIVADA" : "PUBLICA", publica);
        if (entrada == null) throw conflito("A ordem cadastrada desta modalidade é fixa.");
        return entrada;
    }
    private boolean podeEditarAtiva(Viagem v) {
        if ("PRIVADA".equals(v.getModalidade())) return !coletas.usaParadas(v.getTurma().getId(), v.getSentido());
        return "PUBLICA".equals(v.getModalidade()) && publicas.findById(v.getRotaPublicaId())
                .filter(p -> p.getModo() == ModoRota.FLEXIVEL).isPresent();
    }
    @Transactional(readOnly=true)
    public boolean ordemConfigurada(Long turma, String sentido, Long publica) {
        String chave = escopo(turma, sentido, publica);
        return ordens.existsById(chave + ":" + hojeOrdem()) ||
                (ordens.existsById(chave + ":PREFERIDA") && !ordens.existsById(chave + ":AUTOMATICA"));
    }
    private List<PontoColetaPrivadaDTO> ordemConfigurada(Viagem v, List<PontoColetaPrivadaDTO> pontos) {
        return aplicarOrdemConfigurada(v.getTurma().getId(), v.getSentido(), v.getRotaPublicaId(),
                v.getIniciadaEm().atZone(clock.getZone()).toLocalDate(), pontos);
    }
    List<PontoColetaPrivadaDTO> aplicarOrdemConfigurada(Long turma, String sentido, Long publica, LocalDate data,
            List<PontoColetaPrivadaDTO> pontos) {
        String chave = escopo(turma, sentido, publica), dia = data.toString();
        var manual = escolha(chave + ":" + dia);
        if (manual != null) return SequenciaOperacional.aplicar(pontos, manual, EXTREMOS);
        var preferida = escolha(chave + ":PREFERIDA");
        return preferida == null || ordens.existsById(chave + ":AUTOMATICA") ? null : SequenciaOperacional.preferida(pontos, preferida);
    }

    private String tokenPrevia(String escopo, List<PontoColetaPrivadaDTO> pontos, List<String> manual, List<String> preferida) {
        return SequenciaOperacional.versao(escopo + "|" + hojeOrdem() + "|" + jsonOrdem(pontos) + jsonOrdem(manual) +
                jsonOrdem(preferida) + ordens.existsById(escopo + ":AUTOMATICA"));
    }
    private List<OrdemRoteiroDTO.Item> itens(List<PontoColetaPrivadaDTO> pontos, Set<String> fixas, List<RegistroOperacional> registros) {
        var porAluno = new HashMap<Long, EstadoOperacional>();
        registros.forEach(r -> porAluno.put(r.aluno.getId(), r.estado));
        return pontos.stream().map(p -> {
            String id = SequenciaOperacional.chave(p);
            var estados = p.passageiros().stream().map(a -> porAluno.get(a.getId())).filter(Objects::nonNull).distinct().toList();
            String estado = estados.size() > 1 ? "MISTO" : estados.isEmpty() ? "PREVISTA" : estados.getFirst().name();
            String identificacao = p.passageiros().size() == 1 ? p.passageiros().getFirst().getNome() : p.tipo().equals("PARADA") ? "Parada compartilhada" : p.nome();
            return new OrdemRoteiroDTO.Item(id, p.nome(), identificacao, estado, !fixas.contains(id));
        }).toList();
    }
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<OperacaoService> transacional;
    record DadosPreviaOrdem(EntradaPlano entrada, String versao, List<String> manual, List<String> preferida, boolean usarPreferida) {}

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public DadosPreviaOrdem lerPreviaOrdem(Long turmaId, String sentido, Long publica, String uid) {
        donoTurma(turmas.findById(turmaId).orElseThrow(this::naoEncontrado), uid);
        var entrada = entradaEditavel(turmaId, sentido, publica);
        String chave = escopo(turmaId, sentido, publica);
        var manual = escolha(chave + ":" + hojeOrdem());
        var preferida = escolha(chave + ":PREFERIDA");
        return new DadosPreviaOrdem(entrada, tokenPrevia(chave, entrada.pontos(), manual, preferida),
                manual, preferida, preferida != null && !ordens.existsById(chave + ":AUTOMATICA"));
    }

    public OrdemRoteiroDTO previaOrdem(Long turmaId, String sentido, Long publica, String uid) {
        var dados = transacional.getObject().lerPreviaOrdem(turmaId, sentido, publica, uid);
        var pontos = dados.entrada().pontos();
        var manual = dados.manual();
        var preferida = dados.preferida();
        // A chamada externa ocorre após a leitura transacional dos pontos.
        var proposta = planejamento.sugerir(pontos, dados.entrada().modalidade(), "VOLTA".equals(sentido));
        var sugerida = proposta.aplicar(pontos);
        var chaves = SequenciaOperacional.chaves(pontos);
        boolean manualAtual = manual != null && manual.size() == chaves.size() &&
                new HashSet<>(manual).equals(new HashSet<>(chaves));
        boolean usarPreferida = dados.usarPreferida();
        var efetiva = manualAtual ? SequenciaOperacional.aplicar(pontos, manual, EXTREMOS) :
                usarPreferida ? SequenciaOperacional.preferida(pontos, preferida) : sugerida;
        String origem = manualAtual ? "MANUAL" : manual != null ? "RASCUNHO_DESATUALIZADO" :
                usarPreferida ? "PREFERIDA" :
                proposta.fonte() == PlanejamentoLogistico.Fonte.APROXIMADA ? "SUGERIDA_LOCAL" : "SUGERIDA_OFICIAL";
        return new OrdemRoteiroDTO(dados.versao(), origem, false,
                preferida != null, proposta.fonte().name(), itens(efetiva, EXTREMOS, List.of()), SequenciaOperacional.chaves(sugerida));
    }
    @Transactional
    public void salvarPreviaOrdem(Long turmaId, String sentido, Long publica, String uid, OrdemRoteiroDTO.Pedido pedido) {
        var turma = turmas.lockById(turmaId).orElseThrow(this::naoEncontrado);
        donoTurma(turma, uid);
        var entrada = entradaEditavel(turmaId, sentido, publica);
        String chave = escopo(turmaId, sentido, publica), dia = chave + ":" + hojeOrdem(), favorita = chave + ":PREFERIDA";
        var manual = escolha(dia); var preferida = escolha(favorita);
        exigirVersao(pedido, tokenPrevia(chave, entrada.pontos(), manual, preferida));
        String automatica = chave + ":AUTOMATICA";
        ordens.limparRascunhos(chave + ":", dia, favorita, automatica);
        if ("AUTOMATICA".equals(pedido.acao())) {
            apagarEscolha(dia);
            if (preferida != null) salvarEscolha(automatica, List.of());
        } else if ("USAR_PREFERIDA".equals(pedido.acao())) {
            if (preferida == null) throw conflito("Ainda não há rota preferida neste sentido.");
            apagarEscolha(dia); apagarEscolha(automatica);
        } else {
            exigirAcaoSalvar(pedido);
            SequenciaOperacional.aplicar(entrada.pontos(), pedido.chaves(), EXTREMOS);
            salvarEscolha(dia, pedido.chaves());
            if ("PREFERIDA".equals(pedido.acao())) {
                salvarEscolha(favorita, pedido.chaves());
                apagarEscolha(automatica);
            }
        }
    }
    private void exigirVersao(OrdemRoteiroDTO.Pedido pedido, String versao) {
        if (pedido == null || !versao.equals(pedido.versao())) throw conflito("O roteiro ou os embarques mudaram. Atualize antes de editar.");
    }
    private void exigirAcaoSalvar(OrdemRoteiroDTO.Pedido pedido) {
        if (!"SALVAR".equals(pedido.acao()) && !"PREFERIDA".equals(pedido.acao()))
            throw new IllegalArgumentException("Ação de ordem inválida.");
    }

    private Set<String> fixasAtivas(OperacaoViagem o, List<PontoColetaPrivadaDTO> pontos, List<RegistroOperacional> rs) {
        var estados = new HashMap<Long,EstadoOperacional>();
        rs.forEach(r -> estados.put(r.aluno.getId(), r.estado));
        Set<String> fixas = new HashSet<>(EXTREMOS);
        boolean voltaPrivada = "PRIVADA".equals(o.viagem.getModalidade()) && "VOLTA".equals(o.sentido);
        int ultimaResolvida = conclusoesValidas(o,pontos,rs).size();
        for (int i = 1; i < pontos.size()-1; i++) {
            var p = pontos.get(i);
            boolean elegivel = !p.passageiros().isEmpty() && p.passageiros().stream().allMatch(a ->
                    estados.get(a.getId()) == EstadoOperacional.AGUARDANDO ||
                    (voltaPrivada && estados.get(a.getId()) == EstadoOperacional.EMBARCADO));
            if (!elegivel) {
                fixas.add(SequenciaOperacional.chave(p));
                ultimaResolvida = i;
            }
        }
        // Não atravessa visita já resolvida. Protege também pontos vazios e mistos.
        for (int i = 1; i <= ultimaResolvida; i++) fixas.add(SequenciaOperacional.chave(pontos.get(i)));
        return fixas;
    }
    private boolean emMovimento(OperacaoViagem o, String uid) {
        var fix = gpsViagem.consultar(o.referenciaId, uid);
        return "ATUALIZADA".equals(fix.estado()) && fix.observadoEm() != null &&
                !fix.observadoEm().isBefore(clock.instant().minusSeconds(8)) &&
                fix.precisao() != null && fix.precisao() <= 35 && fix.velocidade() != null && fix.velocidade() >= 1.7;
    }
    private String tokenAtiva(OperacaoViagem o, List<RegistroOperacional> rs) {
        return SequenciaOperacional.versao(o.id + ":" + o.getOrdemRevisao() + ":" +
                rs.stream().map(r -> r.id + "/" + r.versao + "/" + r.estado).toList()+":"+new TreeMap<>(o.getConclusoesParadas()));
    }
    private void validarAtivaEditavel(OperacaoViagem o) {
        if (!ativa(o)) throw conflito("Viagem encerrada.");
        if (!podeEditarAtiva(o.viagem)) throw conflito("A ordem cadastrada desta modalidade é fixa.");
    }
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public OrdemRoteiroDTO ordemAtiva(Long ref, String uid) {
        var o = buscar(TipoOperacao.VIAGEM, ref); dono(o, uid); validarAtivaEditavel(o);
        var pontos = lerRoteiro(o.getRoteiroEfetivo());
        var rs = registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        var fixas = fixasAtivas(o, pontos, rs);
        var original = SequenciaOperacional.chaves(lerRoteiro(o.getRoteiroJson()));
        var atuais = SequenciaOperacional.chaves(pontos);
        // Novos passageiros aprovados durante a execução não constam no snapshot de partida.
        var livresOrdenadas = new LinkedHashSet<String>();
        original.stream().filter(atuais::contains).filter(p -> !fixas.contains(p)).forEach(livresOrdenadas::add);
        atuais.stream().filter(p -> !fixas.contains(p)).forEach(livresOrdenadas::add);
        var livres = livresOrdenadas.iterator();
        var sugerida = atuais.stream().map(p -> fixas.contains(p) ? p : livres.next()).toList();
        return new OrdemRoteiroDTO(tokenAtiva(o, rs), o.getOrdemRevisao() == 0 ? "VIGENTE" : "MANUAL",
                false, false, "ORIGINAL", itens(pontos, fixas, rs), sugerida);
    }
    @Transactional
    public void salvarOrdemAtiva(Long ref, String uid, OrdemRoteiroDTO.Pedido pedido) {
        var o = buscar(TipoOperacao.VIAGEM, ref); dono(o, uid);
        lock(o); validarAtivaEditavel(o);
        var rs = registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        exigirVersao(pedido, tokenAtiva(o, rs)); exigirAcaoSalvar(pedido);
        var pontos = lerRoteiro(o.getRoteiroEfetivo());
        var nova = SequenciaOperacional.aplicar(pontos, pedido.chaves(), fixasAtivas(o, pontos, rs));
        if (!SequenciaOperacional.chaves(pontos).equals(pedido.chaves())) {
            revisarRoteiroComConclusoes(o,nova);
            publisher.publishEvent(new EventosDeViagem.Radar(o.referenciaId));
            if (telemetria != null) telemetria.revisar(o.viagem,o.getOrdemRevisao(),nova,clock.instant());
            var indice = new HashMap<Long,Integer>();
            for (int i = 0; i < nova.size(); i++) {
                for (var a : nova.get(i).passageiros()) indice.put(a.getId(), i);
            }
            for (var r : rs) r.ordem = indice.get(r.aluno.getId());
        }
        if ("PREFERIDA".equals(pedido.acao())) {
            String chave = escopo(o.viagem.getTurma().getId(), o.sentido, o.viagem.getRotaPublicaId());
            salvarEscolha(chave + ":PREFERIDA", pedido.chaves());
            apagarEscolha(chave + ":AUTOMATICA");
        }
    }

    private static final double RAIO_CHEGADA_METROS=200;
    private void validarIdaPrivada(OperacaoViagem o){
        if(!"PRIVADA".equals(o.viagem.getModalidade())||!"IDA".equals(o.sentido))
            throw conflito("Conclusão coletiva disponível apenas na ida privada.");
    }
    private Double distanciaGpsDestino(PosicaoDTO pos,PontoColetaPrivadaDTO destino){
        if(!"ATUALIZADA".equals(pos.estado())||pos.precisao()==null||!Double.isFinite(pos.precisao())||
                pos.precisao()<0||pos.precisao()>45||pos.latitude()==null||pos.longitude()==null)return null;
        return distanciaMetros(pos.latitude(),pos.longitude(),destino.latitude(),destino.longitude());
    }
    private PontoColetaPrivadaDTO destinoIda(Long ref,String uid){
        var pontos=roteiroViagem(ref,uid);var destino=pontos.getLast();
        if(!"DESTINO".equals(destino.tipo()))throw conflito("Destino da viagem indisponível.");
        return destino;
    }
    @Transactional(readOnly=true) public OperacaoDTO.ConclusaoIda consultarConclusaoIda(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);validarIdaPrivada(o);
        if(!ativa(o))throw conflito("Viagem não está ativa.");
        var pos=gpsViagem.consultar(ref,uid);var distancia=distanciaGpsDestino(pos,destinoIda(ref,uid));
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        return new OperacaoDTO.ConclusaoIda(distancia!=null&&distancia<=RAIO_CHEGADA_METROS,distancia,
            rs.stream().filter(r->r.estado==EstadoOperacional.AGUARDANDO).count(),
            rs.stream().filter(r->r.estado==EstadoOperacional.EMBARCADO).count());
    }
    /** Encerra a IDA privada sob o lock da turma, com registro auditável da chegada.
     * Na chegada normal, confirma os desembarques em lote. Fora da área ou sem GPS
     * confiável, exige motivo e todos os registros resolvidos previamente. */
    @Transactional public void concluirIdaPrivada(Long ref,String uid){
        concluirIdaPrivada(ref,uid,null);
    }
    @Transactional public void concluirIdaPrivada(Long ref,String uid,String motivo){
        concluirIda(ref,uid,motivo,false);
    }
    /** O toque explícito do motorista confirma a saída dos embarcados e a ausência dos
     * que ainda aguardavam. GPS é evidência de auditoria, não condição para esse comando. */
    @Transactional public void concluirIdaColetiva(Long ref,String uid){
        concluirIda(ref,uid,null,true);
    }
    private void concluirIda(Long ref,String uid,String motivo,boolean coletivo){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);lock(o);dono(o,uid);validarIdaPrivada(o);
        if("FINALIZADA".equals(o.viagem.getStatus()))return;
        if(!ativa(o))throw conflito("Viagem não está ativa.");
        if(motivo!=null&&(motivo.isBlank()||motivo.trim().length()>500))
            throw new IllegalArgumentException("Informe o motivo do encerramento manual (até 500 caracteres).");
        var pos=gpsViagem.consultar(ref,uid);
        var distancia=distanciaGpsDestino(pos,destinoIda(ref,uid));
        boolean manual=motivo!=null||(coletivo&&(distancia==null||distancia>RAIO_CHEGADA_METROS));
        if(coletivo&&manual)motivo="Encerramento coletivo confirmado pelo motorista; GPS fora da área ou indisponível.";
        if(!manual&&(distancia==null||distancia>RAIO_CHEGADA_METROS))
            throw conflito("GPS fora da área de chegada ou indisponível. Atualize e confirme o encerramento manual com motivo.");
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        for(var r:rs)em.refresh(r);
        if(!coletivo&&rs.stream().anyMatch(r->r.estado==EstadoOperacional.AGUARDANDO))
            throw conflito("Resolva passageiros aguardando antes de encerrar.");
        if(!coletivo&&manual&&rs.stream().anyMatch(r->r.estado==EstadoOperacional.EMBARCADO))
            throw conflito("Há passageiros na van: confirme desembarques antes de encerrar manualmente.");
        String autor="USUARIO:"+usuario(uid).getId();
        for(var r:rs){
            if(r.estado==EstadoOperacional.EMBARCADO)
                alterar(o,r,new OperacaoDTO.Alteracao(EstadoOperacional.DESEMBARCADO,false,r.versao,null),autor,"MOTORISTA",true);
            else if(coletivo&&r.estado==EstadoOperacional.AGUARDANDO)
                alterar(o,r,new OperacaoDTO.Alteracao(EstadoOperacional.NAO_EMBARCOU,false,r.versao,null),autor,"MOTORISTA",true);
        }
        o.registrarConclusaoIda(manual?"MANUAL":"GPS",manual?motivo.trim():null,autor,clock.instant(),
            pos.estado(),pos.latitude(),pos.longitude(),pos.precisao(),pos.observadoEm(),distancia);
        operacoes.saveAndFlush(o);
        cicloViagem.encerrarRota(o.viagem.getTurma().getId());
    }
    private static double distanciaMetros(double lat1,double lon1,double lat2,double lon2){
        double a=Math.pow(Math.sin(Math.toRadians(lat2-lat1)/2),2)+
            Math.cos(Math.toRadians(lat1))*Math.cos(Math.toRadians(lat2))*Math.pow(Math.sin(Math.toRadians(lon2-lon1)/2),2);
        return 6371000*2*Math.asin(Math.sqrt(Math.min(1,a)));
    }
    private ResponseStatusException naoEncontrado(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Operação ou passageiro não encontrado.");}
    private ResponseStatusException conflito(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
    private Usuario usuario(String uid){return usuarios.findByFirebaseUid(uid).orElseThrow(()->new AccessDeniedException("Perfil inválido."));}
    private OperacaoViagem buscar(TipoOperacao tipo,Long ref){return operacoes.findByTipoAndReferenciaId(tipo,ref).orElseThrow(this::naoEncontrado);}
    private void dono(OperacaoViagem o,String uid){
        var u=usuario(uid);
        if(!"MOTORISTA".equals(u.getTipo())||!o.motorista.getId().equals(u.getId()))
            throw new AccessDeniedException("Operação de outro motorista.");
        if(o.tipo==TipoOperacao.VIAGEM)viagemDisponivel(o);
    }
    private Viagem viagemDisponivel(OperacaoViagem o){
        var viagem=o.viagem;
        if(viagem==null||viagem.getTurma()==null||viagem.getTurma().isExcluido())throw naoEncontrado();
        return viagem;
    }
    private void lock(OperacaoViagem o){
        if(o.tipo==TipoOperacao.VIAGEM){
            var viagem=viagemDisponivel(o);
            var t=turmas.lockById(viagem.getTurma().getId()).orElseThrow(this::naoEncontrado);
            em.refresh(t,LockModeType.PESSIMISTIC_WRITE);
            em.refresh(viagem);
        }
        else{var e=excursoes.lockById(o.execucao.getExcursao().getId()).orElseThrow(this::naoEncontrado);em.refresh(e,LockModeType.PESSIMISTIC_WRITE);em.refresh(o.execucao);}
        // A operação pode ter sido carregada antes de esperar pelo lock do agregado.
        // Releia sua versão, roteiro e conclusões antes de qualquer read-modify-write.
        em.refresh(o);
    }
    private boolean ativa(OperacaoViagem o){return o.tipo==TipoOperacao.VIAGEM?"EM_ANDAMENTO".equals(o.viagem.getStatus()):o.execucao.getEstado()==EstadoExecucaoExcursao.EM_ANDAMENTO;}
    @EventListener @Transactional public void viagem(EventosDeViagem.Viagem e){
        if("INICIADA".equals(e.tipo()))prepararViagem(viagens.findById(e.id()).orElseThrow(this::naoEncontrado), e.plano(), false);
        else ciclo(TipoOperacao.VIAGEM,e.id(),e.tipo());
    }
    @EventListener @Transactional public void excursao(EventosDeViagem.Excursao e){
        if("INICIADA".equals(e.tipo()))prepararExcursao(execucoes.findById(e.id()).orElseThrow(this::naoEncontrado));
        else ciclo(TipoOperacao.EXCURSAO,e.id(),e.tipo());
    }
    private void ciclo(TipoOperacao tipo,Long id,String evento){
        var o=operacoes.findByTipoAndReferenciaId(tipo,id).orElse(null);
        if("VALIDAR_ENCERRAMENTO".equals(evento)){
            if(o==null)throw conflito("Controle operacional indisponível.");
            if(tipo==TipoOperacao.VIAGEM&&"PRIVADA".equals(o.viagem.getModalidade())&&
                registros.countByOperacaoIdAndEstado(o.id,EstadoOperacional.AGUARDANDO)>0)
                throw conflito("Resolva passageiros aguardando antes de encerrar.");
            return;
        }
        if(o==null)return;
        if(tipo==TipoOperacao.VIAGEM&&("FINALIZADA".equals(evento)||"CANCELADA".equals(evento))){
            for(var pedido:alteracoes.findByOperacaoIdAndEstadoOrderByIdAsc(o.id,"PENDENTE")){
                pedido.estado="CANCELADA";pedido.decididaEm=clock.instant();pedido.decisor="ENCERRAMENTO";
            }
        }
        if("VALIDAR_FIM".equals(evento)){if(registros.countByOperacaoIdAndEstado(o.id,EstadoOperacional.EMBARCADO)>0)throw conflito("Há passageiros na van: confirme desembarques antes de encerrar.");return;}
        publisher.publishEvent(new EventosDeViagem.Operacao(o.id,null,"VIAGEM_"+evento,"CICLO:"+o.id+":"+evento));
    }
    private OperacaoViagem nova(TipoOperacao tipo,Long ref,Usuario motorista,String sentido){var o=new OperacaoViagem();o.tipo=tipo;o.referenciaId=ref;o.motorista=motorista;o.sentido=sentido;return o;}
    private void adicionar(OperacaoViagem o,Long aluno,InscricaoExcursao inscricao,String nome,Long parada,int ordem,double lat,double lon,Set<Long> vistos){
        Long identidade=aluno==null?inscricao.getId():aluno;if(!vistos.add(identidade))return;
        var r=new RegistroOperacional();r.operacao=o;r.aluno=aluno==null?null:em.getReference(Usuario.class,aluno);r.inscricao=inscricao;r.nome=nome;r.paradaId=parada;r.ordem=ordem;r.latitude=lat;r.longitude=lon;registros.save(r);
    }
    private void prepararViagem(Viagem v, PlanejamentoLogistico.Plano plano, boolean legada){
        if(operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,v.getId()).isPresent())return;
        var o=nova(TipoOperacao.VIAGEM,v.getId(),v.getTurma().getMotorista(),v.getSentido());o.viagem=v;var vistos=new HashSet<Long>();
        LocalDate data=v.getIniciadaEm().atZone(clock.getZone()).toLocalDate();
        if(!"PRIVADA".equals(v.getModalidade())&&!"PUBLICA".equals(v.getModalidade()))
            throw conflito("Viagem antiga sem modalidade explícita; não é seguro reconstruir roteiro.");
        var publica="PUBLICA".equals(v.getModalidade())
            ?publicas.findById(v.getRotaPublicaId()).orElseThrow(()->conflito("Rota pública desta viagem não encontrada."))
            :null;
        if(publica!=null&&!java.util.Objects.equals(publica.getTurma().getId(),v.getTurma().getId()))
            throw conflito("Rota pública de outra turma.");
        List<PontoColetaPrivadaDTO> rota;
        if(publica!=null){
            rota = roteiroPublico.pontos(publica, data, v.getSentido(), true);
            if (plano != null && publica.getModo() != ModoRota.FLEXIVEL)
                throw conflito("O modo da rota mudou durante o planejamento.");
            if (publica.getModo() == ModoRota.FLEXIVEL) {
                var manual = legada ? null : ordemConfigurada(v, rota);
                if (manual != null) rota = manual;
                else if (plano != null) rota = plano.aplicar(rota);
                else if (!legada && planejamento.usaMatriz()) throw conflito("Revise o planejamento antes de iniciar.");
                else rota = planejamento.planejar(rota, OrcamentoMatrizViaria.Modalidade.PUBLICA_FLEXIVEL, false).aplicar(rota);
            }
        }else{
            boolean flexivel = !coletas.usaParadas(v.getTurma().getId(), v.getSentido());
            rota=coletas.roteiroPartida(v.getTurma().getId(),v.getSentido(),false);
            if (flexivel) {
                var manual = legada ? null : ordemConfigurada(v, rota);
                if (manual != null) rota = manual;
                else if (plano != null) rota = plano.aplicar(rota);
                else if (!legada && planejamento.usaMatriz()) throw conflito("Revise o planejamento antes de iniciar.");
                else rota = planejamento.planejar(rota, OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA, false).aplicar(rota);
            } else if (plano != null) throw conflito("O modo da coleta mudou durante o planejamento.");
            var esperados=presencas.findByDataAndTurmaId(data,v.getTurma().getId()).stream().filter(p->PresencasEsperadas.inclui(p.getStatus(),v.getSentido())).map(p->p.getUsuario().getId()).collect(java.util.stream.Collectors.toSet());
            var presentes=rota.stream().flatMap(p->p.passageiros().stream()).map(PassageiroRotaDTO::getId).collect(java.util.stream.Collectors.toSet());
            if(!presentes.equals(esperados))throw conflito("Há passageiros sem ponto confirmado; revise o planejamento.");
        }
        var idsRoteiro = new HashSet<Long>();
        for (var ponto : rota) for (var passageiro : ponto.passageiros()) {
            if (!idsRoteiro.add(passageiro.getId())) throw conflito("Há passageiros em mais de um ponto do roteiro.");
        }
        try{o.salvarRoteiro(new ObjectMapper().writeValueAsString(rota));}catch(Exception ex){throw conflito("Não foi possível salvar o roteiro operacional.");}
        if (telemetria != null) telemetria.iniciar(v,legada ? null : rota,legada ? null : plano == null ? 0L : plano.consultasDirectionsPlanejamento(),clock.instant());
        operacoes.saveAndFlush(o);int n=0;
        for(var p:rota){for(var a:p.passageiros())adicionar(o,a.getId(),null,a.getNome(),p.paradaId(),n,p.latitude(),p.longitude(),vistos);n++;}
        Integer capacidade=turmas.capacidadeAtual(v.getTurma().getId());
        if(capacidade!=null&&vistos.size()>capacidade)throw conflito("Passageiros confirmados excedem a capacidade da viagem.");
        registros.flush();publisher.publishEvent(new EventosDeViagem.Operacao(o.id,null,"VIAGEM_INICIADA","CICLO:"+o.id+":INICIADA"));
    }

    record CoordenadaMapbox(double latitude,double longitude){
        @Override public String toString(){return "CoordenadaMapbox[dados privados]";}
    }
    record ReservaMapbox(long revisao,long consultas,List<CoordenadaMapbox> pontos,double precisao,boolean origemGps){
        @Override public String toString(){return "ReservaMapbox[dados privados]";}
    }
    record PreparacaoMapbox(List<CoordenadaMapbox> pontos,double precisao,String origemUsada,
            String motivoFallback,Integer heading){
        @Override public String toString(){return "PreparacaoMapbox[dados privados]";}
    }

    private OperacaoViagem autorizarMapbox(Long ref,String uid,long revisao){
        var o=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,ref)
            .orElseThrow(()->new AccessDeniedException("Operação indisponível."));
        dono(o,uid);lock(o);dono(o,uid);
        var turma=o.viagem.getTurma();
        if(turma.isExcluido()||!turma.getMotorista().getId().equals(o.motorista.getId()))
            throw new AccessDeniedException("Operação indisponível.");
        if(!ativa(o)||revisao!=o.getOrdemRevisao())throw conflito("Viagem encerrada ou roteiro desatualizado.");
        return o;
    }
    private Optional<PreparacaoMapbox> prepararMapboxAutorizado(OperacaoViagem o,Long ref,String uid,int inicio,int fim,
            boolean habilitado,com.bevans.controller.MapboxGatewayController.Origem origem){
        if(!habilitado)throw new OrcamentoMatrizViaria.Indisponivel("Desativado",0);
        var pontos=lerRoteiro(o.getRoteiroEfetivo());
        if(inicio<1||fim<inicio||fim>=pontos.size()||fim-inicio>=24)
            throw new OrcamentoMatrizViaria.Indisponivel("TrechoLocal",15);
        var fix=gpsViagem.consultar(ref,uid);
        String motivo=motivoOrigem(origem,fix);
        double latitude,longitude,precisao;
        Integer heading=null;
        if(motivo==null){
            latitude=origem.latitude();longitude=origem.longitude();precisao=origem.accuracy();
            if(origem.heading()!=null&&Double.isFinite(origem.heading())&&origem.heading()>=0&&origem.heading()<360
                &&origem.speed()!=null&&Double.isFinite(origem.speed())&&origem.speed()>=2.0&&origem.speed()<=45)
                heading=(int)Math.floor(origem.heading());
        }else{
            if(!"ATUALIZADA".equals(fix.estado())||fix.latitude()==null||fix.longitude()==null||
                fix.precisao()==null||!Double.isFinite(fix.precisao())||fix.precisao()<=0||fix.precisao()>35)return Optional.empty();
            latitude=fix.latitude();longitude=fix.longitude();precisao=fix.precisao();
        }
        var coords=new ArrayList<CoordenadaMapbox>();
        coords.add(new CoordenadaMapbox(latitude,longitude));
        for(int i=inicio;i<=fim;i++){
            var p=pontos.get(i);coords.add(new CoordenadaMapbox(p.latitude(),p.longitude()));
        }
        return Optional.of(new PreparacaoMapbox(List.copyOf(coords),precisao,motivo==null?"CLIENTE":"TELEMETRIA",motivo,heading));
    }
    private String motivoOrigem(com.bevans.controller.MapboxGatewayController.Origem origem,PosicaoDTO fix){
        if(origem==null||origem.observadoEm()==null)return "AUSENTE";
        Instant agora=clock.instant();
        if(origem.observadoEm().isBefore(agora.minusSeconds(15)))return "EXPIRADA";
        if(origem.observadoEm().isAfter(agora.plusSeconds(5)))return "FUTURA";
        if(origem.latitude()==null||origem.longitude()==null||!Double.isFinite(origem.latitude())||
            !Double.isFinite(origem.longitude())||!TerritorioBrasil.contem(origem.latitude(),origem.longitude()))
            return "FORA_TERRITORIO";
        if(origem.accuracy()==null||!Double.isFinite(origem.accuracy())||origem.accuracy()<=0||origem.accuracy()>55)
            return "PRECISAO_BAIXA";
        if(fix.latitude()!=null&&fix.longitude()!=null&&fix.observadoEm()!=null){
            double segundos=Math.max(1,Math.abs(Duration.between(fix.observadoEm(),origem.observadoEm()).toNanos()/1_000_000_000.0));
            if(distanciaMetros(fix.latitude(),fix.longitude(),origem.latitude(),origem.longitude())/segundos>50)
                return "SALTO_IMPLAUSIVEL";
        }
        return null;
    }

    // A primeira transação autoriza e resolve origem, sem reservar cota nem manter lock durante HTTP.
    @Transactional(timeout=5)
    public Optional<PreparacaoMapbox> prepararMapbox(Long ref,String uid,long revisao,int inicio,int fim,boolean habilitado,
            com.bevans.controller.MapboxGatewayController.Origem origem){
        var o=autorizarMapbox(ref,uid,revisao);
        return prepararMapboxAutorizado(o,ref,uid,inicio,fim,habilitado,origem);
    }
    private ReservaMapbox consumirMapbox(OperacaoViagem o,Long ref,long revisao,PreparacaoMapbox prep){
        long consultas=orcamentoMapbox.reservarNavegacao(ref);
        if(telemetria!=null)telemetria.registrarDirections(o.viagem,clock.instant(),consultas);
        return new ReservaMapbox(revisao,consultas,prep.pontos(),prep.precisao(),true);
    }
    // Revalida titular e revisão sob lock antes de qualquer contador persistido.
    @Transactional(timeout=5)
    public ReservaMapbox reservarMapboxPreparado(Long ref,String uid,long revisao,PreparacaoMapbox prep){
        var o=autorizarMapbox(ref,uid,revisao);
        return consumirMapbox(o,ref,revisao,prep);
    }
    @Transactional(timeout=5)
    public ReservaMapbox reservarMapbox(Long ref,String uid,long revisao,int inicio,int fim,boolean habilitado){
        var o=autorizarMapbox(ref,uid,revisao);
        var prep=prepararMapboxAutorizado(o,ref,uid,inicio,fim,habilitado,null)
            .orElseThrow(()->new OrcamentoMatrizViaria.Indisponivel("SemGps",0));
        return consumirMapbox(o,ref,revisao,prep);
    }
    @Transactional(readOnly=true) public List<PontoColetaPrivadaDTO> roteiroViagem(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);
        return lerRoteiro(o.getRoteiroEfetivo());
    }
    private List<PontoColetaPrivadaDTO> lerRoteiro(String json) {
        if(json==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Esta operação antiga não possui roteiro completo salvo. Não é seguro reconstruí-lo com dados atuais.");
        try{
            List<PontoColetaPrivadaDTO> pontos=new ObjectMapper().readValue(json,new TypeReference<List<PontoColetaPrivadaDTO>>(){});
            if(pontos==null||pontos.size()<2)throw new IllegalArgumentException();return List.copyOf(pontos);
        }catch(Exception ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Roteiro operacional salvo indisponível.");}
    }
    private void prepararExcursao(ExecucaoExcursao x){
        if(operacoes.findByTipoAndReferenciaId(TipoOperacao.EXCURSAO,x.getId()).isPresent())return;
        var o=nova(TipoOperacao.EXCURSAO,x.getId(),x.getExcursao().getOrganizador(),x.getSentido());o.execucao=x;operacoes.saveAndFlush(o);var vistos=new HashSet<Long>();
        List<PontoRoteiroExcursaoDTO> pontos;
        try{pontos=new ObjectMapper().readValue(x.getRoteiroJson(),new TypeReference<List<PontoRoteiroExcursaoDTO>>(){});}catch(Exception ex){throw conflito("Snapshot indisponível.");}
        int n=0;for(var p:pontos){for(var a:p.participantes()){
            var i=inscricoes.findById(a.inscricaoId()).filter(v->v.getExcursao().getId().equals(x.getExcursao().getId())&&v.getEstado()==StatusInscricaoExcursao.CONFIRMADA).orElseThrow(()->conflito("Inscrição incompatível com a execução."));
            adicionar(o,null,i,a.nome(),p.paradaId(),n,p.latitude(),p.longitude(),vistos);
        }n++;}registros.flush();publisher.publishEvent(new EventosDeViagem.Operacao(o.id,null,"VIAGEM_INICIADA","CICLO:"+o.id+":INICIADA"));
    }
    @Transactional public void prepararLegada(TipoOperacao tipo,Long id,String uid){
        var u=usuario(uid);if(!"MOTORISTA".equals(u.getTipo()))throw new AccessDeniedException("Somente motorista.");
        if(tipo==TipoOperacao.VIAGEM){var v=viagens.findById(id).orElseThrow(this::naoEncontrado);if(!v.getTurma().getMotorista().getId().equals(u.getId()))throw new AccessDeniedException("Viagem alheia.");turmas.lockById(v.getTurma().getId()).orElseThrow(this::naoEncontrado);em.refresh(v);if(!"EM_ANDAMENTO".equals(v.getStatus()))throw conflito("Viagem encerrada.");prepararViagem(v, null, true);}
        else{var x=execucoes.findById(id).orElseThrow(this::naoEncontrado);if(!x.getExcursao().getOrganizador().getId().equals(u.getId()))throw new AccessDeniedException("Excursão alheia.");excursoes.lockById(x.getExcursao().getId()).orElseThrow(this::naoEncontrado);em.refresh(x);if(x.getEstado()!=EstadoExecucaoExcursao.EM_ANDAMENTO)throw conflito("Execução encerrada.");prepararExcursao(x);}
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public OperacaoDTO painel(TipoOperacao tipo,Long ref,String uid){
        var o=buscar(tipo,ref);dono(o,uid);var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);long a=rs.stream().filter(r->r.estado==EstadoOperacional.AGUARDANDO).count(),b=rs.stream().filter(r->r.estado==EstadoOperacional.EMBARCADO).count(),n=rs.stream().filter(r->r.estado==EstadoOperacional.NAO_EMBARCOU).count(),d=rs.stream().filter(r->r.estado==EstadoOperacional.DESEMBARCADO).count();
        return new OperacaoDTO(o.id,o.tipo,o.referenciaId,o.sentido,new OperacaoDTO.Contadores(rs.size(),a,b,n,d),rs.stream().map(this::dto).toList(),o.viagem==null?null:o.viagem.getModalidade(),o.getOrdemRevisao(),alteracaoAtivaHabilitada&&ativa(o)&&o.tipo==TipoOperacao.VIAGEM?alteracoes.countByOperacaoIdAndEstado(o.id,"PENDENTE"):0);
    }
    // As chaves seguem o índice/tipo/id do snapshot usado pelo aplicativo.
    private String chaveConclusao(PontoColetaPrivadaDTO ponto,int indice){
        return indice+":"+ponto.tipo()+":"+(ponto.paradaId()==null?"":ponto.paradaId());
    }
    private boolean paradaResolvida(OperacaoViagem o,PontoColetaPrivadaDTO ponto,List<RegistroOperacional> rs){
        var estados=new HashMap<Long,EstadoOperacional>();
        for(var r:rs)if(!r.revogado&&r.aluno!=null)estados.put(r.aluno.getId(),r.estado);
        boolean desembarque="DESTINO".equals(ponto.tipo())||
                ("PRIVADA".equals(o.viagem.getModalidade())&&"VOLTA".equals(o.sentido));
        for(var a:ponto.passageiros()){
            var estado=estados.get(a.getId());
            if(estado==null||estado==EstadoOperacional.AGUARDANDO||(desembarque&&estado==EstadoOperacional.EMBARCADO))return false;
        }
        return !"DESTINO".equals(ponto.tipo())||rs.stream().filter(r->!r.revogado)
            .allMatch(r->r.estado==EstadoOperacional.NAO_EMBARCOU||r.estado==EstadoOperacional.DESEMBARCADO);
    }
    private List<String> conclusoesValidas(OperacaoViagem o,List<PontoColetaPrivadaDTO> pontos,List<RegistroOperacional> rs){
        var validas=new ArrayList<String>();
        for(int i=1;i<pontos.size();i++){
            var chave=chaveConclusao(pontos.get(i),i);
            if(!Objects.equals(o.getConclusoesParadas().get(chave),o.getOrdemRevisao())||!paradaResolvida(o,pontos.get(i),rs))break;
            validas.add(chave);
        }
        return List.copyOf(validas);
    }
    private void revisarRoteiroComConclusoes(OperacaoViagem o,List<PontoColetaPrivadaDTO> novos){
        if(o.getConclusoesParadas().isEmpty()){o.revisarOrdem(jsonOrdem(novos));return;}
        var anteriores=lerRoteiro(o.getRoteiroEfetivo());
        var validas=conclusoesValidas(o,anteriores,registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id));
        var preservadas=new ArrayList<String>();
        for(int i=1;i<Math.min(anteriores.size(),novos.size());i++){
            var chave=chaveConclusao(anteriores.get(i),i);
            if(!validas.contains(chave)||!jsonOrdem(anteriores.get(i)).equals(jsonOrdem(novos.get(i))))break;
            preservadas.add(chave);
        }
        o.revisarOrdem(jsonOrdem(novos));
        o.getConclusoesParadas().clear();
        for(var chave:preservadas)o.getConclusoesParadas().put(chave,o.getOrdemRevisao());
    }
    @Transactional
    public OperacaoDTO.Snapshot concluirParada(Long ref,String uid,OperacaoDTO.ConclusaoParadaRequest pedido){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);lock(o);dono(o,uid);
        var turma=o.viagem.getTurma();
        if(turma.isExcluido()||!Objects.equals(turma.getMotorista().getId(),o.motorista.getId()))throw new AccessDeniedException("Operação indisponível.");
        if(pedido==null||pedido.revisao()==null||pedido.chave()==null||pedido.concluida()==null)
            throw new IllegalArgumentException("Informe revisão, parada e conclusão.");
        if(!ativa(o)||pedido.revisao()!=o.getOrdemRevisao())throw conflito("Viagem encerrada ou roteiro desatualizado.");
        var pontos=lerRoteiro(o.getRoteiroEfetivo());
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        int indice=-1;
        for(int i=1;i<pontos.size();i++)if(chaveConclusao(pontos.get(i),i).equals(pedido.chave())){indice=i;break;}
        if(indice<1)throw conflito("Parada fora do roteiro vigente.");
        var validas=new ArrayList<>(conclusoesValidas(o,pontos,rs));
        if(pedido.concluida()){
            if(!validas.contains(pedido.chave())){
                if(indice!=validas.size()+1||!paradaResolvida(o,pontos.get(indice),rs))
                    throw conflito("Resolva os passageiros e conclua as paradas em ordem.");
                validas.add(pedido.chave());
            }
        }else if(indice<=validas.size())validas.subList(indice-1,validas.size()).clear();
        var novo=new HashMap<String,Long>();
        for(var chave:validas)novo.put(chave,o.getOrdemRevisao());
        if(!novo.equals(o.getConclusoesParadas())){
            o.getConclusoesParadas().clear();o.getConclusoesParadas().putAll(novo);
        }
        return new OperacaoDTO.Snapshot(painel(TipoOperacao.VIAGEM,ref,uid),pontos,List.copyOf(validas));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public OperacaoDTO.Snapshot snapshotViagem(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);
        if(!ativa(o))throw conflito("Viagem encerrada.");
        var pontos=lerRoteiro(o.getRoteiroEfetivo());
        return new OperacaoDTO.Snapshot(painel(TipoOperacao.VIAGEM,ref,uid),pontos,conclusoesValidas(o,pontos,registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id)));
    }
    /** Snapshot e progressão da excursão sob o mesmo lock das mutações operacionais. */
    public record ProgressoExcursao(Long excursaoId,Long execucaoId,long revisao,List<Integer> indicesPendentes){}
    public record ConclusaoExcursao(Long revisao,Integer indice){}
    private List<PontoRoteiroExcursaoDTO> pontosExcursao(OperacaoViagem o){
        if(o.execucao==null||o.execucao.getSnapshotVersao()!=1)throw conflito("Roteiro de excursão indisponível.");
        var pontos=lerJson(o.execucao.getRoteiroJson(),new TypeReference<List<PontoRoteiroExcursaoDTO>>(){});
        if(pontos==null||pontos.isEmpty()||pontos.stream().anyMatch(p->p==null||p.tipo()==null||p.participantes()==null))throw conflito("Roteiro de excursão indisponível.");
        return pontos;
    }
    static boolean paradaExcursaoResolvida(PontoRoteiroExcursaoDTO p,Map<Long,EstadoOperacional> estados){
        boolean desembarque=Set.of("DESEMBARQUE","DESTINO").contains(p.tipo());
        if(!Set.of("COLETA","DESEMBARQUE","DESTINO").contains(p.tipo()))return false;
        for(var a:p.participantes()){
            var estado=estados.get(a.inscricaoId());
            if(estado==null||estado==EstadoOperacional.AGUARDANDO||(desembarque&&estado==EstadoOperacional.EMBARCADO))return false;
        }
        return !"DESTINO".equals(p.tipo())||estados.values().stream().allMatch(e->e==EstadoOperacional.DESEMBARCADO||e==EstadoOperacional.NAO_EMBARCOU);
    }
    private Map<Long,EstadoOperacional> estadosExcursao(OperacaoViagem o){
        var estados=new HashMap<Long,EstadoOperacional>();
        for(var r:registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id))if(!r.revogado&&r.inscricao!=null)estados.put(r.inscricao.getId(),r.estado);
        return estados;
    }
    private int primeiroDestino(List<PontoRoteiroExcursaoDTO> pontos){return "ORIGEM".equals(pontos.getFirst().tipo())?1:0;}
    private String chaveExcursao(int i){return "EXCURSAO:"+i;}
    private List<Integer> pendentesExcursao(OperacaoViagem o,List<PontoRoteiroExcursaoDTO> pontos,Map<Long,EstadoOperacional> estados){
        var pendentes=new ArrayList<Integer>();boolean pendente=false;
        for(int i=primeiroDestino(pontos);i<pontos.size();i++){
            if(!pendente&&(!Objects.equals(o.getConclusoesParadas().get(chaveExcursao(i)),o.getOrdemRevisao())||!paradaExcursaoResolvida(pontos.get(i),estados)))pendente=true;
            if(pendente)pendentes.add(i);
        }
        return List.copyOf(pendentes);
    }
    private OperacaoViagem operacaoExcursaoAtiva(Long ref,String uid){
        var o=buscar(TipoOperacao.EXCURSAO,ref);dono(o,uid);lock(o);dono(o,uid);
        if(!ativa(o)||o.execucao.getExcursao().getEstado()!=EstadoExcursao.PUBLICADA||!Objects.equals(o.execucao.getExcursao().getOrganizador().getId(),o.motorista.getId()))throw conflito("Execução indisponível.");
        return o;
    }
    private ProgressoExcursao progresso(OperacaoViagem o){
        return new ProgressoExcursao(o.execucao.getExcursao().getId(),o.execucao.getId(),o.versao,pendentesExcursao(o,pontosExcursao(o),estadosExcursao(o)));
    }
    @Transactional
    public ProgressoExcursao progressoExcursao(Long ref,String uid){return progresso(operacaoExcursaoAtiva(ref,uid));}
    @Transactional
    public ProgressoExcursao concluirParadaExcursao(Long ref,String uid,ConclusaoExcursao pedido){
        var o=operacaoExcursaoAtiva(ref,uid);
        if(pedido==null||pedido.revisao()==null||pedido.indice()==null||pedido.revisao()!=o.versao)throw conflito("Consulte a progressão oficial.");
        var pontos=pontosExcursao(o);var estados=estadosExcursao(o);var pendentes=pendentesExcursao(o,pontos,estados);
        if(pendentes.isEmpty()||!Objects.equals(pendentes.getFirst(),pedido.indice())||!paradaExcursaoResolvida(pontos.get(pedido.indice()),estados))
            throw conflito("Resolva os passageiros e confirme a próxima parada oficial.");
        o.getConclusoesParadas().put(chaveExcursao(pedido.indice()),o.getOrdemRevisao());
        em.flush();
        return progresso(o);
    }
    static boolean janelaExcursaoValida(List<Integer> pendentes,int inicio,int fim){
        return pendentes!=null&&!pendentes.isEmpty()&&inicio>=0&&fim>=inicio&&fim-inicio<24
            &&pendentes.getFirst()==inicio&&fim<=pendentes.getLast()&&fim-inicio+1<=pendentes.size()
            &&pendentes.subList(0,fim-inicio+1).equals(java.util.stream.IntStream.rangeClosed(inicio,fim).boxed().toList());
    }
    private void invalidarConclusoesExcursao(OperacaoViagem o){
        if(o.getConclusoesParadas().isEmpty())return;
        var pendentes=pendentesExcursao(o,pontosExcursao(o),estadosExcursao(o));
        for(int i:pendentes)o.getConclusoesParadas().remove(chaveExcursao(i));
    }
    private RegistroOperacional propriaExcursao(OperacaoViagem o,String uid){
        var u=usuario(uid);
        if(!"PASSAGEIRO".equals(u.getTipo())||o.execucao==null||o.execucao.getExcursao().getEstado()==EstadoExcursao.CANCELADA)throw naoEncontrado();
        var matches=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id).stream().filter(r->!r.revogado&&r.inscricao!=null
            &&r.inscricao.getEstado()==StatusInscricaoExcursao.CONFIRMADA&&Objects.equals(r.inscricao.getExcursao().getId(),o.execucao.getExcursao().getId())
            &&r.inscricao.getPassageiro()!=null&&Objects.equals(r.inscricao.getPassageiro().getId(),u.getId())).toList();
        if(matches.size()!=1)throw naoEncontrado();
        return matches.getFirst();
    }
    public record ExecucaoIndividual(Long execucaoId,String sentido,EstadoExecucaoExcursao estado,Instant iniciadaEm,Instant finalizadaEm){}
    @Transactional(readOnly=true)
    public List<ExecucaoIndividual> minhasExecucoesExcursao(Long inscricaoId,String uid){
        var u=usuario(uid);
        if(!"PASSAGEIRO".equals(u.getTipo()))throw naoEncontrado();
        var i=inscricoes.findByIdAndPassageiroId(inscricaoId,u.getId()).orElseThrow(this::naoEncontrado);
        if(i.getEstado()!=StatusInscricaoExcursao.CONFIRMADA||i.getExcursao().getEstado()==EstadoExcursao.CANCELADA)return List.of();
        var resultado=new ArrayList<ExecucaoIndividual>();
        for(var x:execucoes.findByExcursaoIdOrderByIdAsc(i.getExcursao().getId())){
            var o=operacoes.findByTipoAndReferenciaId(TipoOperacao.EXCURSAO,x.getId()).orElse(null);
            if(o==null)continue;
            var matches=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id).stream().filter(r->!r.revogado&&r.inscricao!=null
                &&r.inscricao.getEstado()==StatusInscricaoExcursao.CONFIRMADA&&Objects.equals(r.inscricao.getExcursao().getId(),i.getExcursao().getId())
                &&r.inscricao.getPassageiro()!=null&&Objects.equals(r.inscricao.getPassageiro().getId(),u.getId())).toList();
            if(matches.size()==1&&Objects.equals(matches.getFirst().inscricao.getId(),inscricaoId))
                resultado.add(new ExecucaoIndividual(x.getId(),x.getSentido(),x.getEstado(),x.getIniciadaEm(),x.getFinalizadaEm()));
        }
        return List.copyOf(resultado);
    }
    @Transactional(readOnly=true) public OperacaoDTO.Registro minhaExcursao(Long ref,String uid){return dto(propriaExcursao(buscar(TipoOperacao.EXCURSAO,ref),uid));}
    @Transactional(readOnly=true) public List<OperacaoDTO.Evento> historicoMinhaExcursao(Long ref,String uid){return historico(propriaExcursao(buscar(TipoOperacao.EXCURSAO,ref),uid));}
    @Transactional public OperacaoDTO.Registro alterarMinhaExcursao(Long ref,String uid,OperacaoDTO.Alteracao d){
        var o=buscar(TipoOperacao.EXCURSAO,ref);lock(o);var r=propriaExcursao(o,uid);
        return alterar(o,r,d,"USUARIO:"+usuario(uid).getId(),"PASSAGEIRO",false);
    }
    // Solicitações são vinculadas à execução, não ao status diário genérico.
    private Usuario passageiroAlteracao(OperacaoViagem o,String uid){
        var u=usuario(uid);
        if(!"PASSAGEIRO".equals(u.getTipo())||o.viagem==null||
                !vinculos.existsByTurmaIdAndAlunoIdAndStatus(o.viagem.getTurma().getId(),u.getId(),"APROVADO"))
            throw new AccessDeniedException("Passageiro não autorizado.");
        return u;
    }
    private String impedimentoAlteracao(OperacaoViagem o){
        if(!alteracaoAtivaHabilitada)return "Alteração durante viagem ainda indisponível.";
        if(!ativa(o))return "A viagem não está mais ativa.";
        if(!"PRIVADA".equals(o.viagem.getModalidade())||coletas.usaParadas(o.viagem.getTurma().getId(),o.sentido))
            return "Alteração em viagem ativa disponível apenas no porta a porta privado.";
        if(o.viagem.getIniciadaEm()==null||!LocalDate.now(clock).equals(o.viagem.getIniciadaEm().atZone(clock.getZone()).toLocalDate()))
            return "A viagem pertence a outro dia.";
        if(o.getRoteiroJson()==null)return "Roteiro operacional indisponível.";
        return null;
    }
    private boolean alteravel(RegistroOperacional r,String sentido){
        return r==null||r.estado==EstadoOperacional.AGUARDANDO||
            ("VOLTA".equals(sentido)&&r.estado==EstadoOperacional.EMBARCADO);
    }
    private String impedimentoRegistro(OperacaoViagem o,RegistroOperacional r,List<RegistroOperacional> rs){
        if(!alteravel(r,o.sentido))return "Sua parada já foi resolvida. Fale com o motorista.";
        if(r!=null&&rs.stream().anyMatch(outro->outro.ordem>=r.ordem&&!alteravel(outro,o.sentido)))
            return "A parada está no trecho já atendido. Fale com o motorista.";
        if(r==null){
            Integer capacidade=turmas.capacidadeAtual(o.viagem.getTurma().getId());
            if(capacidade!=null&&rs.size()>=capacidade)return "A viagem atingiu a capacidade de passageiros.";
        }
        return null;
    }
    private void exigirAlteravel(OperacaoViagem o,RegistroOperacional r,List<RegistroOperacional> rs){
        String erro=impedimentoAlteracao(o);if(erro==null)erro=impedimentoRegistro(o,r,rs);
        if(erro!=null)throw conflito(erro);
    }
    private AlteracaoViagemDTO.Item itemAlteracao(AlteracaoViagem a,boolean novo){
        return new AlteracaoViagemDTO.Item(a.id,a.aluno.getNome(),a.enderecoId,a.enderecoNome,a.estado,a.criadaEm,novo&&!a.cancelamento,a.cancelamento);
    }
    private String nomeEndereco(Endereco a){
        String s=java.util.stream.Stream.of(a.getApelido(),a.getRua(),a.getNumero(),a.getBairro())
            .filter(Objects::nonNull).map(String::trim).filter(v->!v.isEmpty()).collect(java.util.stream.Collectors.joining(" · "));
        if(s.isBlank())s="Ponto confirmado no mapa";
        return s.substring(0,Math.min(500,s.length()));
    }
    private Endereco enderecoAlteracao(Long id,Long aluno,boolean bloquear){
        if(id==null||id<=0)throw new IllegalArgumentException("Selecione um endereço cadastrado.");
        var a=(bloquear?enderecos.lockById(id):enderecos.findById(id)).orElseThrow(this::naoEncontrado);
        if(a.getUsuario()==null||!aluno.equals(a.getUsuario().getId()))throw new AccessDeniedException("Endereço de outro titular.");
        EnderecoService.validarCoordenadas(a.getLatitude(),a.getLongitude());return a;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AlteracaoViagemDTO.Minha minhaAlteracao(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);var u=passageiroAlteracao(o,uid);
        String erro=impedimentoAlteracao(o);
        var r=registros.findByOperacaoIdAndAlunoId(o.id,u.getId()).orElse(null);
        if(erro==null)erro=impedimentoRegistro(o,r,registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id));
        var ultimo=alteracoes.findFirstByOperacaoIdAndAlunoIdOrderByIdDesc(o.id,u.getId()).orElse(null);
        boolean volta=podePlanejarVolta(o);
        Long enderecoVolta=null;
        if(volta){
            var p=presencas.findByUsuarioIdAndTurmaIdAndData(u.getId(),o.viagem.getTurma().getId(),LocalDate.now(clock)).orElse(null);
            if(p!=null&&PresencasEsperadas.inclui(p.getStatus(),"VOLTA")){
                var a=p.getEnderecoVolta()!=null?p.getEnderecoVolta():p.getEndereco();
                if(a!=null)enderecoVolta=a.getId();
            }
        }
        return new AlteracaoViagemDTO.Minha(erro==null,o.sentido,erro,ultimo==null?null:itemAlteracao(ultimo,r==null),volta,enderecoVolta,
            erro==null&&r!=null&&r.estado==EstadoOperacional.AGUARDANDO);
    }
    private boolean podePlanejarVolta(OperacaoViagem o){
        return alteracaoAtivaHabilitada&&ativa(o)&&"PRIVADA".equals(o.viagem.getModalidade())&&"IDA".equals(o.sentido)&&
            o.viagem.getIniciadaEm()!=null&&LocalDate.now(clock).equals(o.viagem.getIniciadaEm().atZone(clock.getZone()).toLocalDate())&&
            !coletas.usaParadas(o.viagem.getTurma().getId(),"VOLTA");
    }
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value="rotasOtimizadas",allEntries=true)
    public void planejarVoltaDuranteIda(Long ref,String uid,AlteracaoViagemDTO.Pedido pedido){
        var o=buscar(TipoOperacao.VIAGEM,ref);passageiroAlteracao(o,uid);
        lock(o);var u=passageiroAlteracao(o,uid);
        if(!podePlanejarVolta(o))throw conflito("Planejamento antecipado disponível durante a ida privada para a volta porta a porta.");
        var endereco=enderecoAlteracao(pedido==null?null:pedido.enderecoId(),u.getId(),true);
        var turma=o.viagem.getTurma();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(u.getId(),turma.getId(),LocalDate.now(clock)).orElseGet(()->{
            var nova=new Presenca();nova.setTurma(turma);nova.setUsuario(u);nova.setData(LocalDate.now(clock));return nova;
        });
        String statusAnterior=p.getStatus();
        boolean ida=PresencasEsperadas.inclui(p.getStatus(),"IDA");
        if(ida&&p.getEnderecoIda()==null&&!coletas.usaParadas(turma.getId(),"IDA"))p.setEnderecoIda(p.getEndereco());
        p.setStatus(ida?"AMBOS":"VOLTA");
        p.setEnderecoVolta(endereco);
        p.setEndereco(ida&&p.getEnderecoIda()!=null?p.getEnderecoIda():endereco);
        presencas.saveAndFlush(p);
        if(avisosPresenca!=null)avisosPresenca.alterada(turma.getId(),u.getId(),LocalDate.now(clock),statusAnterior,p.getStatus());
    }
    @Transactional
    public AlteracaoViagemDTO.Item solicitarAlteracao(Long ref,String uid,AlteracaoViagemDTO.Pedido pedido){
        var o=buscar(TipoOperacao.VIAGEM,ref);passageiroAlteracao(o,uid);
        lock(o);var u=passageiroAlteracao(o,uid);
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        var r=rs.stream().filter(v->u.getId().equals(v.aluno.getId())).findFirst().orElse(null);
        exigirAlteravel(o,r,rs);
        var a=enderecoAlteracao(pedido==null?null:pedido.enderecoId(),u.getId(),false);
        var anterior=alteracoes.findFirstByOperacaoIdAndAlunoIdOrderByIdDesc(o.id,u.getId()).orElse(null);
        if(anterior!=null&&"PENDENTE".equals(anterior.estado)){
            if(!anterior.cancelamento&&Objects.equals(anterior.enderecoId,a.getId())&&anterior.latitude==a.getLatitude()&&anterior.longitude==a.getLongitude())
                return itemAlteracao(anterior,r==null);
            throw conflito("Cancele o pedido pendente antes de enviar outro.");
        }
        if(alteracoes.countByOperacaoIdAndAlunoId(o.id,u.getId())>=5)throw conflito("Limite de alterações desta viagem atingido.");
        if(r!=null&&r.latitude==a.getLatitude()&&r.longitude==a.getLongitude())throw conflito("Este ponto já consta no roteiro.");
        var nova=new AlteracaoViagem();nova.operacao=o;nova.aluno=u;nova.enderecoId=a.getId();
        nova.enderecoNome=nomeEndereco(a);nova.latitude=a.getLatitude();nova.longitude=a.getLongitude();nova.criadaEm=clock.instant();
        alteracoes.saveAndFlush(nova);
        avisoAlteracao(nova,r==null?"ALTERACAO_EMBARQUE_TARDIO":"ALTERACAO_ENDERECO",o.motorista.getId());
        return itemAlteracao(nova,r==null);
    }
    @Transactional
    public AlteracaoViagemDTO.Item solicitarCancelamentoPresenca(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);passageiroAlteracao(o,uid);
        lock(o);var u=passageiroAlteracao(o,uid);
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        var r=rs.stream().filter(v->u.getId().equals(v.aluno.getId())).findFirst().orElse(null);
        exigirCancelavel(o,r,rs);
        var anterior=alteracoes.findFirstByOperacaoIdAndAlunoIdOrderByIdDesc(o.id,u.getId()).orElse(null);
        if(anterior!=null&&"PENDENTE".equals(anterior.estado)){
            if(anterior.cancelamento)return itemAlteracao(anterior,false);
            throw conflito("Cancele o pedido pendente antes de enviar outro.");
        }
        if(alteracoes.countByOperacaoIdAndAlunoId(o.id,u.getId())>=5)throw conflito("Limite de alterações desta viagem atingido.");
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(u.getId(),o.viagem.getTurma().getId(),LocalDate.now(clock)).orElseThrow(()->conflito("Presença indisponível."));
        if(!PresencasEsperadas.inclui(p.getStatus(),o.sentido))throw conflito("Não há presença confirmada neste sentido.");
        var endereco="IDA".equals(o.sentido)?p.getEnderecoIda():p.getEnderecoVolta();
        if(endereco==null)endereco=p.getEndereco();
        if(endereco==null)throw conflito("Endereço da presença indisponível.");
        var nova=new AlteracaoViagem();nova.operacao=o;nova.aluno=u;nova.cancelamento=true;
        nova.enderecoId=endereco.getId();nova.enderecoNome=nomeEndereco(endereco);
        nova.latitude=r.latitude;nova.longitude=r.longitude;nova.criadaEm=clock.instant();
        alteracoes.saveAndFlush(nova);
        avisoAlteracao(nova,"ALTERACAO_CANCELAMENTO",o.motorista.getId());
        return itemAlteracao(nova,false);
    }
    private void exigirCancelavel(OperacaoViagem o,RegistroOperacional r,List<RegistroOperacional> rs){
        if(r==null||r.estado!=EstadoOperacional.AGUARDANDO)throw conflito("Cancelamento disponível apenas antes do embarque.");
        exigirAlteravel(o,r,rs);
    }
    private void revogarPresenca(OperacaoViagem o,AlteracaoViagem a,RegistroOperacional r,List<RegistroOperacional> rs,String uid){
        exigirCancelavel(o,r,rs);
        if(r.latitude!=a.latitude||r.longitude!=a.longitude)throw conflito("O ponto mudou desde o pedido. Solicite novamente.");
        var pontos=new ArrayList<>(lerRoteiro(o.getRoteiroEfetivo()));
        int ordem=r.ordem;
        if(ordem<1||ordem>=pontos.size()-1||pontos.get(ordem).passageiros().size()!=1||
                !a.aluno.getId().equals(pontos.get(ordem).passageiros().getFirst().getId()))
            throw conflito("O roteiro mudou. Atualize o controle.");
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(a.aluno.getId(),o.viagem.getTurma().getId(),LocalDate.now(clock))
                .orElseThrow(()->conflito("Presença indisponível."));
        if(!PresencasEsperadas.inclui(p.getStatus(),o.sentido))throw conflito("A presença mudou. Atualize.");
        boolean ida="IDA".equals(o.sentido);
        String outro=ida?"VOLTA":"IDA";
        boolean manter=PresencasEsperadas.inclui(p.getStatus(),outro);
        var restante=ida?p.getEnderecoVolta():p.getEnderecoIda();
        if(manter&&restante==null)restante=p.getEndereco();
        if(ida){p.setEnderecoIda(null);p.setEnderecoVolta(manter?restante:null);}
        else{p.setEnderecoVolta(null);p.setEnderecoIda(manter?restante:null);}
        p.setStatus(manter?outro:"NAO_VOU");p.setEndereco(manter?restante:null);
        pontos.remove(ordem);
        r.revogado=true;r.autor="USUARIO:"+usuario(uid).getId();r.origem="MOTORISTA";r.atualizadoEm=clock.instant();
        for(var outroRegistro:rs)if(outroRegistro.ordem>ordem)outroRegistro.ordem--;
        revisarRoteiroComConclusoes(o,pontos);
        publisher.publishEvent(new EventosDeViagem.Radar(o.referenciaId));
        if (telemetria != null) telemetria.revisar(o.viagem,o.getOrdemRevisao(),pontos,clock.instant());
        presencas.save(p);registros.flush();operacoes.flush();
    }
    @Transactional
    public void cancelarAlteracao(Long ref,Long id,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);passageiroAlteracao(o,uid);
        lock(o);var u=passageiroAlteracao(o,uid);
        var a=alteracoes.findById(id).filter(v->v.operacao.id.equals(o.id)&&v.aluno.getId().equals(u.getId())).orElseThrow(this::naoEncontrado);
        if("CANCELADA".equals(a.estado))return;
        if(!"PENDENTE".equals(a.estado))throw conflito("O pedido já foi analisado.");
        a.estado="CANCELADA";a.decididaEm=clock.instant();a.decisor="USUARIO:"+u.getId();
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<AlteracaoViagemDTO.Item> alteracoesPendentes(Long ref,String uid){
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);
        if(!alteracaoAtivaHabilitada||!ativa(o))return List.of();
        var ids=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id).stream().map(r->r.aluno.getId()).collect(java.util.stream.Collectors.toSet());
        return alteracoes.findByOperacaoIdAndEstadoOrderByIdAsc(o.id,"PENDENTE").stream().map(a->itemAlteracao(a,!ids.contains(a.aluno.getId()))).toList();
    }
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value="rotasOtimizadas",allEntries=true)
    public void decidirAlteracao(Long ref,Long id,String uid,AlteracaoViagemDTO.Decisao decisao){
        if(decisao==null||decisao.aprovar()==null)throw new IllegalArgumentException("Informe a decisão.");
        var o=buscar(TipoOperacao.VIAGEM,ref);dono(o,uid);lock(o);dono(o,uid);
        var a=alteracoes.findById(id).filter(v->v.operacao.id.equals(o.id)).orElseThrow(this::naoEncontrado);
        String estado=decisao.aprovar()?"APROVADA":"RECUSADA";
        if(estado.equals(a.estado))return;
        if(!"PENDENTE".equals(a.estado))throw conflito("O pedido já foi analisado ou cancelado.");
        if(decisao.aprovar()){
            if(!vinculos.existsByTurmaIdAndAlunoIdAndStatus(o.viagem.getTurma().getId(),a.aluno.getId(),"APROVADO"))
                throw conflito("Passageiro não está mais vinculado à turma.");
            var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
            var r=rs.stream().filter(v->a.aluno.getId().equals(v.aluno.getId())).findFirst().orElse(null);
            if(a.cancelamento){
                exigirCancelavel(o,r,rs);
                if(!Boolean.TRUE.equals(decisao.confirmouAusencia()))throw conflito("Confirme que o passageiro não está na van.");
            }else exigirAlteravel(o,r,rs);
            var fix=gpsViagem.consultar(ref,uid);
            if(!"ATUALIZADA".equals(fix.estado())||fix.observadoEm()==null||fix.observadoEm().isBefore(clock.instant().minusSeconds(12))||
                    fix.precisao()==null||fix.precisao()>35||fix.velocidade()==null||fix.velocidade()>0.5)
                throw conflito("Pare a van e aguarde uma posição GPS recente antes de aprovar.");
            if(a.cancelamento){
                revogarPresenca(o,a,r,rs,uid);
                a.estado=estado;a.decididaEm=clock.instant();a.decisor="USUARIO:"+usuario(uid).getId();
                avisoAlteracao(a,"ALTERACAO_APROVADA",a.aluno.getId());
                return;
            }
            var endereco=enderecoAlteracao(a.enderecoId,a.aluno.getId(),true);
            if(a.latitude!=endereco.getLatitude()||a.longitude!=endereco.getLongitude()||!a.enderecoNome.equals(nomeEndereco(endereco)))
                throw conflito("O endereço mudou desde o pedido. Recuse e solicite um novo pedido.");
            var original=lerRoteiro(o.getRoteiroEfetivo());
            var novo=new PassageiroRotaDTO(a.aluno.getId(),a.aluno.getNome(),a.latitude,a.longitude);
            var ponto=new PontoColetaPrivadaDTO("INDIVIDUAL",null,novo.getNome(),a.latitude,a.longitude,List.of(novo));
            var estados=new HashMap<Long,EstadoOperacional>();
            for(var registro:rs)estados.put(registro.aluno.getId(),registro.estado);
            InsercaoLogisticaAtiva.Resultado resultado;
            try{
                resultado=InsercaoLogisticaAtiva.inserir(original,ponto,r==null?null:r.ordem,estados,o.sentido,
                    turmas.capacidadeAtual(o.viagem.getTurma().getId()));
            }catch(IllegalArgumentException ex){throw conflito(ex.getMessage());}
            var pontos=resultado.pontos();
            int ordem=resultado.ordem();
            // Valida e sincroniza todos os índices, sem mudar a ordem relativa dos demais.
            var indice=new HashMap<Long,Integer>();
            for(int i=0;i<pontos.size();i++)for(var passageiro:pontos.get(i).passageiros())
                if(indice.put(passageiro.getId(),i)!=null)throw conflito("Passageiro duplicado no roteiro.");
            for(var registro:rs){
                Integer novaOrdem=indice.get(registro.aluno.getId());
                if(novaOrdem==null)throw conflito("O roteiro mudou. Atualize o controle.");
                registro.ordem=novaOrdem;
            }
            if(r==null){
                var arquivado=registros.findByOperacaoIdAndAlunoIdAndRevogadoTrue(o.id,a.aluno.getId()).orElse(null);
                if(arquivado==null)adicionar(o,a.aluno.getId(),null,novo.getNome(),null,ordem,a.latitude,a.longitude,new HashSet<>());
                else{
                    arquivado.revogado=false;arquivado.ordem=ordem;arquivado.latitude=a.latitude;arquivado.longitude=a.longitude;
                    arquivado.nome=novo.getNome();arquivado.estado=EstadoOperacional.AGUARDANDO;
                    arquivado.autor="USUARIO:"+usuario(uid).getId();arquivado.origem="MOTORISTA";arquivado.atualizadoEm=clock.instant();
                }
            }else{
                r.latitude=a.latitude;r.longitude=a.longitude;
                r.autor="USUARIO:"+usuario(uid).getId();r.origem="MOTORISTA";r.atualizadoEm=clock.instant();
            }
            revisarRoteiroComConclusoes(o,pontos);
            publisher.publishEvent(new EventosDeViagem.Radar(o.referenciaId));
            if (telemetria != null) telemetria.revisar(o.viagem,o.getOrdemRevisao(),pontos,clock.instant());
            var turma=o.viagem.getTurma();
            var p=presencas.findByUsuarioIdAndTurmaIdAndData(a.aluno.getId(),turma.getId(),LocalDate.now(clock)).orElseGet(()->{
                var nova=new Presenca();nova.setTurma(turma);nova.setUsuario(a.aluno);nova.setData(LocalDate.now(clock));return nova;
            });
            String outro="IDA".equals(o.sentido)?"VOLTA":"IDA";
            boolean ambos=PresencasEsperadas.inclui(p.getStatus(),outro);
            p.setStatus(ambos?"AMBOS":o.sentido);
            if("IDA".equals(o.sentido)){
                if(ambos&&p.getEnderecoVolta()==null)p.setEnderecoVolta(p.getEndereco());
                p.setEnderecoIda(endereco);
            }else{
                if(ambos&&p.getEnderecoIda()==null)p.setEnderecoIda(p.getEndereco());
                p.setEnderecoVolta(endereco);
            }
            p.setEndereco(ambos&&p.getEnderecoIda()!=null?p.getEnderecoIda():endereco);presencas.save(p);
            registros.flush();operacoes.flush();
        }
        a.estado=estado;a.decididaEm=clock.instant();a.decisor="USUARIO:"+usuario(uid).getId();
        avisoAlteracao(a,decisao.aprovar()?"ALTERACAO_APROVADA":"ALTERACAO_RECUSADA",a.aluno.getId());
    }
    private void avisoAlteracao(AlteracaoViagem a,String tipo,Long destinatario){
        publisher.publishEvent(new EventosDeViagem.Direto(tipo,"ALTERACAO_VIAGEM",a.id,destinatario,null,"ALTERACAO:"+a.id+":"+tipo));
    }

    private RegistroOperacional proprio(OperacaoViagem o,String uid){
        var u=usuario(uid);
        if(o.tipo!=TipoOperacao.VIAGEM||!"PASSAGEIRO".equals(u.getTipo()))
            throw new AccessDeniedException("Passageiro não autorizado.");
        var viagem=viagemDisponivel(o);
        if(!vinculos.existsByTurmaIdAndAlunoIdAndStatus(viagem.getTurma().getId(),u.getId(),"APROVADO"))
            throw new AccessDeniedException("Passageiro não autorizado.");
        return registros.findByOperacaoIdAndAlunoId(o.id,u.getId()).orElseThrow(this::naoEncontrado);
    }
    private RegistroOperacional web(OperacaoViagem o,String token){
        String hash;try{hash=TokensExcursao.hash(token);}catch(IllegalArgumentException ex){throw naoEncontrado();}
        var c=credenciais.findByTokenHash(hash).filter(v->v.getExpiraEm().isAfter(clock.instant())).orElseThrow(this::naoEncontrado);
        if(o.tipo!=TipoOperacao.EXCURSAO||!c.getExcursao().getId().equals(o.execucao.getExcursao().getId()))throw naoEncontrado();
        var i=inscricoes.findByCredencialId(c.getId()).orElseThrow(this::naoEncontrado);return registros.findByOperacaoIdAndInscricaoId(o.id,i.getId()).orElseThrow(this::naoEncontrado);
    }
    @Transactional(readOnly=true) public OperacaoDTO.Registro minha(Long ref,String uid){return dto(proprio(buscar(TipoOperacao.VIAGEM,ref),uid));}
    /**
     * Retorna somente a posição operacional do próprio passageiro.
     * Uma parada compartilhada conta uma vez, e apenas enquanto houver embarque aguardando.
     * Sem viagem ativa ou com estado final, não anuncia próximo embarque.
     */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PosicaoEmbarqueDTO posicaoMinha(Long ref,String uid){
        var operacao=buscar(TipoOperacao.VIAGEM,ref);
        var proprio=proprio(operacao,uid);
        boolean aguardando=ativa(operacao)&&proprio.estado==EstadoOperacional.AGUARDANDO;
        Long pendentes=aguardando
            ?registros.contarParadasPendentesAntes(operacao.id,EstadoOperacional.AGUARDANDO,proprio.ordem)
            :null;
        return new PosicaoEmbarqueDTO(ref,proprio.estado,proprio.ordem,pendentes,
            pendentes!=null&&pendentes==0L);
    }
    @Transactional(readOnly=true) public OperacaoDTO.Registro minhaWeb(Long ref,String token){return dto(web(buscar(TipoOperacao.EXCURSAO,ref),token));}
    /**
     * Descobre apenas execuções cujo snapshot contém a própria inscrição confirmada.
     * Não devolve passageiros, paradas, roteiro, coordenadas ou credenciais.
     */
    @Transactional(readOnly=true)
    public List<ExecucaoInscricaoDTO> execucoesWeb(String token){
        String hash;
        try{hash=TokensExcursao.hash(token);}catch(IllegalArgumentException ex){throw naoEncontrado();}
        var credencial=credenciais.findByTokenHash(hash)
                .filter(c->c.getExpiraEm().isAfter(clock.instant()))
                .orElseThrow(this::naoEncontrado);
        var inscricao=inscricoes.findByCredencialId(credencial.getId())
                .filter(i->i.getEstado()==StatusInscricaoExcursao.CONFIRMADA
                        &&i.getExcursao().getEstado()!=EstadoExcursao.CANCELADA
                        &&Objects.equals(i.getExcursao().getId(),credencial.getExcursao().getId()))
                .orElseThrow(this::naoEncontrado);
        return registros.findByInscricaoIdOrderByIdAsc(inscricao.getId()).stream()
                .map(r->r.operacao)
                .filter(o->o!=null&&o.tipo==TipoOperacao.EXCURSAO&&o.execucao!=null
                        &&o.execucao.getExcursao()!=null
                        &&Objects.equals(o.execucao.getExcursao().getId(),credencial.getExcursao().getId()))
                .map(o->new ExecucaoInscricaoDTO(o.execucao.getId(),o.execucao.getSentido(),
                        o.execucao.getEstado(),o.execucao.getIniciadaEm()))
                .distinct()
                .sorted(Comparator.comparing(ExecucaoInscricaoDTO::id))
                .toList();
    }
    @Transactional public OperacaoDTO.Registro alterarDono(TipoOperacao tipo,Long ref,Long registro,String uid,OperacaoDTO.Alteracao d){var o=buscar(tipo,ref);dono(o,uid);lock(o);dono(o,uid);var r=registros.findById(registro).filter(v->v.operacao.id.equals(o.id)).orElseThrow(this::naoEncontrado);var autor="USUARIO:"+usuario(uid).getId();if(d!=null&&(d.revisaoRoteiro()!=null||d.chaveParada()!=null))return confirmarNaParada(o,r,d,autor);return alterar(o,r,d,autor,"MOTORISTA",true);}
    // Registro individual e avanço oficial compartilham o lock e a transação do motorista.
    private OperacaoDTO.Registro confirmarNaParada(OperacaoViagem o,RegistroOperacional r,OperacaoDTO.Alteracao d,String autor){
        if(o.tipo!=TipoOperacao.VIAGEM||o.viagem==null||!"PRIVADA".equals(o.viagem.getModalidade()))
            throw conflito("Confirmação automática disponível apenas na viagem privada.");
        var turma=o.viagem.getTurma();
        if(turma.isExcluido()||!Objects.equals(turma.getMotorista().getId(),o.motorista.getId()))
            throw new AccessDeniedException("Operação indisponível.");
        if(!ativa(o)||d.revisaoRoteiro()==null||!Objects.equals(d.revisaoRoteiro(),o.getOrdemRevisao())||
                d.chaveParada()==null||d.versao()==null||Boolean.TRUE.equals(d.correcao())||d.motivo()!=null)
            throw conflito("Confirmação desatualizada; consulte o roteiro oficial.");
        var esperado="VOLTA".equals(o.sentido)?EstadoOperacional.DESEMBARCADO:EstadoOperacional.EMBARCADO;
        if(d.estado()!=esperado&&d.estado()!=EstadoOperacional.NAO_EMBARCOU)throw conflito("Confirmação incompatível com o sentido da viagem.");
        em.refresh(r);
        if(r.revogado||r.aluno==null)throw conflito("Presença indisponível.");
        var pontos=lerRoteiro(o.getRoteiroEfetivo());
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        var validas=conclusoesValidas(o,pontos,rs);
        int indice=-1;
        for(int i=1;i<pontos.size()-1;i++)if(chaveConclusao(pontos.get(i),i).equals(d.chaveParada())){indice=i;break;}
        if(indice<1||pontos.get(indice).passageiros().stream().noneMatch(a->Objects.equals(a.getId(),r.aluno.getId())))
            throw conflito("Passageiro não pertence à parada.");
        // Uma repetição não gera novo evento e não reconclui uma parada reaberta manualmente.
        if(r.estado==d.estado()){
            if(indice>validas.size()+1||!(d.versao()==r.versao||d.versao()==r.versao-1))
                throw conflito("Registro mudou; consulte o roteiro oficial.");
            return dto(r);
        }
        if(indice!=validas.size()+1||d.versao()!=r.versao)
            throw conflito("Confirme os passageiros da próxima parada oficial.");
        var resultado=alterar(o,r,d,autor,"MOTORISTA",true);
        rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id);
        if(conclusoesValidas(o,pontos,rs).size()==indice-1&&paradaResolvida(o,pontos.get(indice),rs))
            o.getConclusoesParadas().put(d.chaveParada(),o.getOrdemRevisao());
        return resultado;
    }
    @Transactional public OperacaoDTO.Registro alterarMinha(Long ref,String uid,OperacaoDTO.Alteracao d){var o=buscar(TipoOperacao.VIAGEM,ref);lock(o);var r=proprio(o,uid);return alterar(o,r,d,"USUARIO:"+r.aluno.getId(),"PASSAGEIRO",false);}
    @Transactional public OperacaoDTO.Registro alterarWeb(Long ref,String token,OperacaoDTO.Alteracao d){var o=buscar(TipoOperacao.EXCURSAO,ref);lock(o);var r=web(o,token);return alterar(o,r,d,"INSCRICAO:"+r.inscricao.getId(),"WEB",false);}
    private OperacaoDTO.Registro alterar(OperacaoViagem o,RegistroOperacional r,OperacaoDTO.Alteracao d,String autor,String origem,boolean dono){
        em.refresh(r);if(r.revogado)throw conflito("Presença revogada.");if(d==null||d.estado()==null)throw new IllegalArgumentException("Informe o estado.");boolean corrigir=Boolean.TRUE.equals(d.correcao());
        if(!dono&&(corrigir||d.revisaoRoteiro()!=null||d.chaveParada()!=null))throw new AccessDeniedException("Somente motorista corrige ou conclui parada.");
        if(r.estado==d.estado())return dto(r);if(!ativa(o))throw conflito("Viagem encerrada.");
        if(d.versao()==null||d.versao()!=r.versao)throw conflito("Registro mudou; atualize a versão.");
        // Na volta privada, a confirmação explícita do motorista no destino do aluno
        // basta. Não criar evento de embarque fictício para cumprir uma etapa de UI.
        boolean desembarqueDireto=dono&&o.tipo==TipoOperacao.VIAGEM&&o.viagem!=null&&
            "PRIVADA".equals(o.viagem.getModalidade())&&"VOLTA".equals(o.sentido)&&
            r.estado==EstadoOperacional.AGUARDANDO&&d.estado()==EstadoOperacional.DESEMBARCADO;
        if(corrigir){if(d.motivo()==null||d.motivo().isBlank()||d.motivo().length()>500)throw new IllegalArgumentException("Informe motivo da correção (até 500 caracteres).");}
        else if(!desembarqueDireto&&!((r.estado==EstadoOperacional.AGUARDANDO&&(d.estado()==EstadoOperacional.EMBARCADO||d.estado()==EstadoOperacional.NAO_EMBARCOU))||(r.estado==EstadoOperacional.EMBARCADO&&d.estado()==EstadoOperacional.DESEMBARCADO)))throw conflito("Transição inválida; solicite correção ao motorista.");
        if(d.estado()==EstadoOperacional.DESEMBARCADO&&r.estado!=EstadoOperacional.EMBARCADO&&!desembarqueDireto)throw conflito("Desembarque exige embarque válido anterior.");
        var anterior=r.estado;r.estado=d.estado();r.autor=autor;r.origem=origem;r.atualizadoEm=clock.instant();registros.saveAndFlush(r);
        var e=new EventoOperacional();e.registro=r;e.anterior=anterior;e.novo=r.estado;e.autor=autor;e.origem=origem;e.criadoEm=r.atualizadoEm;e.correcao=corrigir;e.motivo=corrigir?d.motivo().trim():null;e.versaoRegistro=r.versao;eventos.saveAndFlush(e);
        if(o.tipo==TipoOperacao.VIAGEM){
            if(!o.getConclusoesParadas().isEmpty()){
                var validas=conclusoesValidas(o,lerRoteiro(o.getRoteiroEfetivo()),registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id));
                o.getConclusoesParadas().keySet().retainAll(validas);
            }
            publisher.publishEvent(new EventosDeViagem.Radar(o.referenciaId));
        }else invalidarConclusoesExcursao(o);
        publisher.publishEvent(new EventosDeViagem.Operacao(o.id,r.id,corrigir?"ESTADO_CORRIGIDO":r.estado==EstadoOperacional.EMBARCADO?"EMBARQUE_CONFIRMADO":r.estado==EstadoOperacional.DESEMBARCADO?"DESEMBARQUE_CONFIRMADO":"NAO_EMBARCOU","REGISTRO:"+r.id+":"+r.versao));return dto(r);
    }
    @Transactional(readOnly=true) public List<OperacaoDTO.Evento> historico(TipoOperacao tipo,Long ref,Long registro,String uid){var o=buscar(tipo,ref);dono(o,uid);var r=registros.findById(registro).filter(v->v.operacao.id.equals(o.id)).orElseThrow(this::naoEncontrado);return historico(r);}
    @Transactional(readOnly=true) public List<OperacaoDTO.Evento> historicoMeu(Long ref,String uid){return historico(proprio(buscar(TipoOperacao.VIAGEM,ref),uid));}
    @Transactional(readOnly=true) public List<OperacaoDTO.Evento> historicoWeb(Long ref,String token){return historico(web(buscar(TipoOperacao.EXCURSAO,ref),token));}
    private List<OperacaoDTO.Evento> historico(RegistroOperacional r){return eventos.findByRegistroIdOrderByIdAsc(r.id).stream().map(e->new OperacaoDTO.Evento(e.id,e.anterior,e.novo,e.autor,e.origem,e.criadoEm,e.correcao,e.motivo,e.versaoRegistro)).toList();}
    private OperacaoDTO.Registro dto(RegistroOperacional r){return new OperacaoDTO.Registro(r.id,r.aluno==null?null:r.aluno.getId(),r.inscricao==null?null:r.inscricao.getId(),r.nome,r.estado,r.versao,r.autor,r.origem,r.atualizadoEm,r.paradaId,r.ordem);}
    @Transactional(readOnly=true) public List<PassageiroRotaDTO> rotaAtiva(Long turma,String sentido){
        var v=viagens.findFirstByTurmaIdAndStatus(turma,"EM_ANDAMENTO").orElse(null);if(v==null)return null;
        if(!sentido.equals(v.getSentido()))throw conflito("A viagem ativa utiliza outro sentido. Encerre-a antes de planejar a próxima.");
        var o=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,v.getId()).orElseThrow(()->new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Snapshot operacional da viagem ativa indisponível."));
        return registros.findByOperacaoIdOrderByOrdemAscIdAsc(o.id).stream().map(r->new PassageiroRotaDTO(r.aluno.getId(),r.nome,r.latitude,r.longitude)).toList();
    }
}
