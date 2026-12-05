package com.bevans.service;

import com.bevans.dto.*;
import com.bevans.model.*;
import com.bevans.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.*;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PosicaoViagemService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private org.springframework.context.ApplicationEventPublisher eventos;
    private final ViagemRepository viagens;
    private final UsuarioRepository usuarios;
    private final AlunoTurmaRepository vinculos;
    private final PosicaoViagemRepository posicoes;
    private final EntityManager em;
    private final Clock clock;
    private final FiltroGpsViagem filtroGps = new FiltroGpsViagem();
    @org.springframework.beans.factory.annotation.Autowired(required=false) private EtaOperacionalService etaOperacional;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private TelemetriaViagemService telemetria;
    @org.springframework.beans.factory.annotation.Autowired private OperacaoViagemRepository operacoes;
    @org.springframework.beans.factory.annotation.Autowired private RegistroOperacionalRepository registros;
    // Somente a rejeição física pode confirmar a transação do contador sem gravar GPS.
    static final class GpsRejeitado extends ResponseStatusException {
        GpsRejeitado(String motivo) { super(HttpStatus.UNPROCESSABLE_ENTITY,motivo); }
    }
    public PosicaoViagemService(ViagemRepository viagens,UsuarioRepository usuarios,
            AlunoTurmaRepository vinculos,PosicaoViagemRepository posicoes,EntityManager em,Clock clock){
        this.viagens=viagens;this.usuarios=usuarios;this.vinculos=vinculos;
        this.posicoes=posicoes;this.em=em;this.clock=clock;
    }
    private Viagem viagem(Long id){return viagens.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Viagem não encontrada."));}
    private Usuario usuario(String uid){return usuarios.findByFirebaseUid(uid).orElseThrow(()->new AccessDeniedException("Sessão sem perfil."));}
    private void dono(Viagem v,Usuario u){
        if(!"MOTORISTA".equals(u.getTipo())||v.getTurma()==null||v.getTurma().isExcluido()||!Objects.equals(v.getTurma().getMotorista().getId(),u.getId()))
            throw new AccessDeniedException("Viagem de outro motorista.");
    }
    private void leitor(Viagem v,Usuario u){
        if(v.getTurma()==null||v.getTurma().isExcluido())throw new AccessDeniedException("Viagem indisponível.");
        if("MOTORISTA".equals(u.getTipo())){dono(v,u);return;}
        if(!"PASSAGEIRO".equals(u.getTipo())||!vinculos.existsByTurmaIdAndAlunoIdAndStatus(v.getTurma().getId(),u.getId(),"APROVADO"))
            throw new AccessDeniedException("Passageiro sem autorização nesta viagem.");
        // Matrícula da turma não equivale a embarque aprovado nesta execução pública.
        // O snapshot operacional congela os participantes do dia e sentido corretos.
        if("PUBLICA".equals(v.getModalidade())){
            var operacao=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,v.getId())
                .orElseThrow(()->new AccessDeniedException("Passageiro sem autorização nesta viagem."));
            if(registros.findByOperacaoIdAndAlunoId(operacao.id,u.getId()).isEmpty())
                throw new AccessDeniedException("Passageiro sem autorização nesta viagem.");
        }
    }
    private boolean ativo(Viagem v){return "EM_ANDAMENTO".equals(v.getStatus());}
    @Transactional(noRollbackFor = GpsRejeitado.class)
    public PosicaoDTO enviar(Long id,String uid,PosicaoRequest d){
        Viagem v = viagem(id);
        Usuario motorista = usuario(uid);
        dono(v, motorista);
        // O encerramento serializa pelo mesmo lock da turma. O refresh já
        // obtém o lock e carrega o estado mais recente na mesma operação.
        em.refresh(v.getTurma(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(v);
        dono(v, motorista);
        if(!ativo(v))throw new ResponseStatusException(HttpStatus.CONFLICT,"Viagem encerrada.");
        PosicaoViagem p=posicoes.findById(id).orElseGet(PosicaoViagem::new);
        var amostra=RegrasGps.validar(d,p,v.getIniciadaEm(),clock);
        try { filtroGps.exigirAceitavel(id,p,amostra); }
        catch (ResponseStatusException e) {
            if (e.getStatusCode().value() != 422) throw e;
            if (telemetria != null) telemetria.rejeitar(v,amostra.recebida());
            throw new GpsRejeitado(e.getReason());
        }
        if(amostra.nova()){
            if (telemetria != null) telemetria.aceitar(v,p,amostra);
            p.atualizar(id,amostra.dados(),amostra.recebida());posicoes.saveAndFlush(p);if(eventos!=null)eventos.publishEvent(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id));}
        return dto(v,p);
    }
    @Transactional(readOnly=true)
    public PosicaoDTO consultar(Long id,String uid){Viagem v=viagem(id);leitor(v,usuario(uid));return dto(v,posicoes.findById(id).orElse(null));}
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public RadarViagemDTO radar(Long id,String uid){
        var v=viagem(id);var u=usuario(uid);leitor(v,u);
        var p=dto(v,posicoes.findById(id).orElse(null));
        return RadarViagemDTO.de(p,etaOperacional==null?null:etaOperacional.minha(v,u,p));
    }
    /** Heartbeat verifica acesso e ciclo, sem recalcular ETA ou ler a posição. */
    @Transactional(readOnly=true)
    public boolean revalidarRadar(Long id,String uid){
        var v=viagem(id);leitor(v,usuario(uid));return ativo(v);
    }
    private PosicaoDTO dto(Viagem v,PosicaoViagem p){
        String estado=RegrasGps.estado(ativo(v),p,clock);
        boolean atual="ATUALIZADA".equals(estado);
        return new PosicaoDTO(v.getId(),estado,atual?p.getLatitude():null,atual?p.getLongitude():null,
                p==null?null:p.getObservadoEm(),p==null?null:p.getRecebidoEm(),atual?p.getPrecisao():null,atual?p.getVelocidade():null,10);
    }
}
