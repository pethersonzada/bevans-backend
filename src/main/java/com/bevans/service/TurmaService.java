
package com.bevans.service;

import com.bevans.exception.ConflitoException;

import com.bevans.exception.RecursoNaoEncontradoException;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bevans.exception.TurmaComRotaAtivaException;
import com.bevans.exception.CapacidadeException;
import com.bevans.dto.VagasTurmaDTO;
import com.bevans.dto.SolicitacaoVagaDTO;
import com.bevans.exception.SolicitacaoConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import com.bevans.model.AlunoTurma;
import com.bevans.model.Turma;
import com.bevans.model.Usuario;
import com.bevans.repository.AlunoTurmaRepository;
import com.bevans.repository.TurmaRepository;
import com.bevans.repository.UsuarioRepository;
import com.bevans.repository.ViagemRepository;

@Service
public class TurmaService {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.context.ApplicationEventPublisher eventos;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private AvisosConfiguracaoService avisos;

    private final TurmaRepository turmaRepository;
    private final UsuarioRepository usuarioRepository;
    private final AlunoTurmaRepository alunoTurmaRepository;
    private final ViagemRepository viagemRepository;
    private final EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private java.time.Clock clock=java.time.Clock.system(java.time.ZoneId.of("America/Recife"));

    public TurmaService(
            TurmaRepository turmaRepository,
            UsuarioRepository usuarioRepository,
            AlunoTurmaRepository alunoTurmaRepository,
            ViagemRepository viagemRepository,
            EntityManager entityManager
    ) {
        this.turmaRepository = turmaRepository;
        this.usuarioRepository = usuarioRepository;
        this.alunoTurmaRepository = alunoTurmaRepository;
        this.viagemRepository = viagemRepository;
        this.entityManager = entityManager;
    }

    private void validarCoordenadas(
            Double latitude,
            Double longitude,
            String campo
    ) {
        if (latitude == null
                || longitude == null
                || !Double.isFinite(latitude)
                || !Double.isFinite(longitude)
                || latitude < -90
                || latitude > 90
                || longitude < -180
                || longitude > 180
                || (latitude == 0.0 && longitude == 0.0)) {

            throw new IllegalArgumentException(
                    "Coordenadas de " + campo
                    + " inválidas ou incompletas."
            );
        }
    }

    private double[] resolverCoordenadas(
            Double latitude,
            Double longitude,
            String enderecoNome,
            String campo
    ) {
        // Coordenadas explícitas têm prioridade.
        // Um par incompleto é inválido.

        if (latitude != null || longitude != null) {
            validarCoordenadas(
                    latitude,
                    longitude,
                    campo
            );

            return new double[]{
                    latitude,
                    longitude
            };
        }

        // O rascunho pode não ter percurso. Nome isolado nunca representa
        // um ponto exato: a escolha deve ser confirmada no mapa.

        if (enderecoNome == null
                || enderecoNome.isBlank()) {

            return null;
        }

        throw new IllegalArgumentException(
                "Selecione e confirme o ponto de " + campo + " no mapa.");
    }

    public Turma criarTurma(Turma turma) {

        if (turma == null) {
            throw new IllegalArgumentException(
                    "Informe os dados da turma."
            );
        }

        if (turma.getMotorista() == null
                || turma.getMotorista().getId() == null) {

            throw new IllegalArgumentException(
                    "O ID do motorista é obrigatório "
                    + "para criar uma turma."
            );
        }

        Usuario motorista = usuarioRepository
                .findById(turma.getMotorista().getId())
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Motorista não encontrado."
                        )
                );

        if (!"MOTORISTA".equalsIgnoreCase(
                motorista.getTipo())) {

            throw new IllegalArgumentException(
                    "O usuário informado não é motorista."
            );
        }

        turma.setMotorista(motorista);
        turma.setId(null);
        turma.setExcluido(false);

        if (turma.getNome() == null
                || turma.getNome().isBlank()) {

            throw new IllegalArgumentException(
                    "Informe o nome da turma."
            );
        }

        turma.setNome(turma.getNome().trim());
        validarCapacidade(turma.getCapacidade());

        turma.setCodigoConvite(novoCodigoConvite());

        // Permite criar um rascunho antes da seleção no mapa.
        // Uma origem ou destino informado continua exigindo validação.
        boolean semOrigem = turma.getOrigemLatitude() == null
                && turma.getOrigemLongitude() == null
                && (turma.getOrigemNome() == null
                    || turma.getOrigemNome().isBlank());

        boolean semDestino = turma.getDestinoLatitude() == null
                && turma.getDestinoLongitude() == null
                && (turma.getDestinoNome() == null
                    || turma.getDestinoNome().isBlank());

        if (semOrigem && semDestino) {
            return turmaRepository.save(turma);
        }

        // Validar destino antes de persistir.

        double[] destino = resolverCoordenadas(
                turma.getDestinoLatitude(),
                turma.getDestinoLongitude(),
                turma.getDestinoNome(),
                "destino"
        );

        // Validar origem antes de persistir.

        double[] origem = resolverCoordenadas(
                turma.getOrigemLatitude(),
                turma.getOrigemLongitude(),
                turma.getOrigemNome(),
                "origem"
        );

        if (destino != null) {
            turma.setDestinoLatitude(destino[0]);
            turma.setDestinoLongitude(destino[1]);
        }
        if (origem != null) {
            turma.setOrigemLatitude(origem[0]);
            turma.setOrigemLongitude(origem[1]);
        }

        // Nenhum endereço fictício é utilizado.
        return turmaRepository.save(turma);
    }

    public List<Turma> listarTurmasPorMotorista(
            Long motoristaId
    ) {
        return turmaRepository.findByMotoristaId(
                motoristaId
        );
    }

    public List<Usuario> listarPassageirosPorTurma(
            Long turmaId
    ) {
        List<AlunoTurma> vinculos =
                alunoTurmaRepository.findByTurmaIdAndStatus(
                        turmaId,
                        "APROVADO"
                );

        return vinculos.stream()
                .map(AlunoTurma::getAluno)
                .collect(Collectors.toList());
    }

    @Transactional
    public void removerAluno(
            Long turmaId,
            Long alunoId
    ) {
        bloquearTurmaSemViagemAtiva(turmaId);
        AlunoTurma vinculo = alunoTurmaRepository
                .findByTurmaIdAndAlunoId(
                        turmaId,
                        alunoId
                )
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Vínculo não encontrado."
                        )
                );

        alunoTurmaRepository.delete(vinculo);
    }

    public List<Turma> listarTurmasDoAluno(
            Long alunoId
    ) {
        return alunoTurmaRepository
                .findByAlunoIdAndStatus(
                        alunoId,
                        "APROVADO"
                )
                .stream()
                .map(AlunoTurma::getTurma)
                .filter(turma -> turma != null)
                .filter(turma -> !turma.isExcluido())
                .distinct()
                .toList();
    }

    // Compatibilidade com o endpoint antigo.
    public Turma buscarTurmaPorAlunoId(
            Long alunoId
    ) {
        return listarTurmasDoAluno(alunoId)
                .stream()
                .findFirst()
                .orElse(null);
    }

    @Transactional
    public Turma atualizarTurma(
            Long turmaId,
            Turma turmaAtualizada
    ) {
        if (turmaAtualizada == null) {
            throw new IllegalArgumentException(
                    "Informe os dados da atualização."
            );
        }

        Turma turma = turmaRepository
                .lockById(turmaId)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Turma não encontrada."
                        )
                );
        entityManager.refresh(turma, LockModeType.PESSIMISTIC_WRITE);
        var percursoAnterior=java.util.Arrays.asList(turma.getOrigemNome(),turma.getOrigemLatitude(),turma.getOrigemLongitude(),turma.getDestinoNome(),turma.getDestinoLatitude(),turma.getDestinoLongitude());
        var turnoAnterior=turma.getTurno();

        if (turmaAtualizada.getCapacidade() != null) {
            validarCapacidade(turmaAtualizada.getCapacidade());
            long ocupados = alunoTurmaRepository.countByTurmaIdAndStatus(turmaId, "APROVADO");
            if (turmaAtualizada.getCapacidade() < ocupados) {
                throw new CapacidadeException("A capacidade não pode ser menor que os passageiros aprovados (" + ocupados + ").");
            }
            turma.setCapacidade(turmaAtualizada.getCapacidade());
        }

        if (turmaAtualizada.getNome() != null
                && !turmaAtualizada.getNome().isBlank()) {

            turma.setNome(
                    turmaAtualizada.getNome().trim()
            );
        }

        if (turmaAtualizada.getTurno() != null
                && !turmaAtualizada.getTurno().isBlank()) {

            turma.setTurno(
                    turmaAtualizada.getTurno().trim()
            );
        }

        boolean destinoNomeMudou =
                turmaAtualizada.getDestinoNome() != null
                && !turmaAtualizada.getDestinoNome()
                        .equals(turma.getDestinoNome());

        boolean origemNomeMudou =
                turmaAtualizada.getOrigemNome() != null
                && !turmaAtualizada.getOrigemNome()
                        .equals(turma.getOrigemNome());

        // Atualizar destino somente se recebeu
        // coordenadas ou um nome diferente.

        if (turmaAtualizada.getDestinoLatitude() != null
                || turmaAtualizada.getDestinoLongitude() != null
                || destinoNomeMudou) {

            String nomeDestino =
                    turmaAtualizada.getDestinoNome() != null
                            ? turmaAtualizada.getDestinoNome()
                            : turma.getDestinoNome();

            double[] destino = resolverCoordenadas(
                    turmaAtualizada.getDestinoLatitude(),
                    turmaAtualizada.getDestinoLongitude(),
                    nomeDestino,
                    "destino"
            );

            if (destino == null) {
                throw new IllegalArgumentException("Confirme o destino no mapa.");
            }
            turma.setDestinoLatitude(destino[0]);
            turma.setDestinoLongitude(destino[1]);
        }

        // Atualizar origem somente se recebeu
        // coordenadas ou um nome diferente.

        if (turmaAtualizada.getOrigemLatitude() != null
                || turmaAtualizada.getOrigemLongitude() != null
                || origemNomeMudou) {

            String nomeOrigem =
                    turmaAtualizada.getOrigemNome() != null
                            ? turmaAtualizada.getOrigemNome()
                            : turma.getOrigemNome();

            double[] origem = resolverCoordenadas(
                    turmaAtualizada.getOrigemLatitude(),
                    turmaAtualizada.getOrigemLongitude(),
                    nomeOrigem,
                    "origem"
            );

            if (origem == null) {
                throw new IllegalArgumentException("Confirme a origem no mapa.");
            }
            turma.setOrigemLatitude(origem[0]);
            turma.setOrigemLongitude(origem[1]);
        }

        if (turmaAtualizada.getDestinoNome() != null) {
            turma.setDestinoNome(
                    turmaAtualizada.getDestinoNome()
            );
        }

        if (turmaAtualizada.getOrigemNome() != null) {
            turma.setOrigemNome(
                    turmaAtualizada.getOrigemNome()
            );
        }

        boolean percursoMudou=!percursoAnterior.equals(java.util.Arrays.asList(turma.getOrigemNome(),turma.getOrigemLatitude(),turma.getOrigemLongitude(),turma.getDestinoNome(),turma.getDestinoLatitude(),turma.getDestinoLongitude()));
        boolean horarioMudou=!java.util.Objects.equals(turnoAnterior,turma.getTurno());
        if((percursoMudou||horarioMudou)&&viagemRepository.existsByTurmaIdAndStatus(turmaId,"EM_ANDAMENTO"))throw new TurmaComRotaAtivaException("Não altere percurso ou turno durante viagem ativa.");
        var salva=turmaRepository.save(turma);
        if(avisos!=null){
            if(percursoMudou)avisos.turma(turmaId,"TURMA",turmaId,"TRAJETO_ALTERADO");
            if(horarioMudou)avisos.turma(turmaId,"TURMA",turmaId,"HORARIO_ALTERADO");
        }return salva;
    }

    @Transactional
    public void solicitarEntradaPorCodigo(
            Long alunoId,
            String codigo
    ) {
        if (codigo == null || codigo.isBlank()) {
            throw new IllegalArgumentException(
                    "Informe o código de convite."
            );
        }

        String codigoSolicitado = codigo.trim().toUpperCase(java.util.Locale.ROOT);
        Turma turma = turmaRepository
                .findByCodigoConvite(codigoSolicitado)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Recurso indisponível."));

        Usuario aluno = usuarioRepository
                .findById(alunoId)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Aluno não encontrado."
                        )
                );

        turma = turmaRepository.lockById(turma.getId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Recurso indisponível."));
        // A regeneração pode ter terminado enquanto a solicitação aguardava o lock.
        entityManager.refresh(turma, LockModeType.PESSIMISTIC_WRITE);
        if (turma.isExcluido()) throw new RecursoNaoEncontradoException("Recurso indisponível.");
        if (!codigoSolicitado.equals(turma.getCodigoConvite())) {
            throw new IllegalArgumentException("Código de convite inválido.");
        }

        if (!"PASSAGEIRO".equals(aluno.getTipo())) {
            throw new IllegalArgumentException(
                    "Somente passageiros podem solicitar entrada em turmas."
            );
        }

        AlunoTurma vinculo = alunoTurmaRepository
                .findByTurmaIdAndAlunoId(
                        turma.getId(),
                        alunoId
                )
                .orElse(null);

        if (vinculo != null) {

            if ("APROVADO".equals(vinculo.getStatus())) {
                throw new ConflitoException(
                        "Você já participa desta turma."
                );
            }

            if ("PENDENTE".equals(vinculo.getStatus())) {
                throw new ConflitoException(
                        "Sua solicitação já está pendente."
                );
            }

        } else {
            vinculo = new AlunoTurma();
            vinculo.setTurma(turma);
            vinculo.setAluno(aluno);
        }

        vinculo.setStatus("PENDENTE");

        alunoTurmaRepository.save(vinculo);
        if(eventos!=null)eventos.publishEvent(new EventosDeViagem.Direto("NOVA_SOLICITACAO","SOLICITACAO_VAGA",vinculo.getId(),turma.getMotorista().getId(),null,"NOVA_VAGA:"+vinculo.getId()+":"+UUID.randomUUID()));
    }

    public List<AlunoTurma> listarAlunosPorStatus(
            Long turmaId,
            String status
    ) {
        return alunoTurmaRepository
                .findByTurmaIdAndStatus(
                        turmaId,
                        status
                );
    }

    @Transactional
    public void analisarSolicitacao(
            Long vinculoId,
            String status
    ) {
        if (status == null) {
            throw new IllegalArgumentException(
                    "Informe APROVADO ou REJEITADO."
            );
        }

        String novoStatus = status.trim().toUpperCase(java.util.Locale.ROOT);

        if (!"APROVADO".equals(novoStatus)
                && !"REJEITADO".equals(novoStatus)) {
            throw new IllegalArgumentException(
                    "Status inválido. Use APROVADO ou REJEITADO."
            );
        }

        Long turmaId = alunoTurmaRepository.turmaIdDoVinculo(vinculoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Solicitação não encontrada."));
        turmaRepository.lockById(turmaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Turma não encontrada."));

        // Consultas escalares depois do lock não reutilizam entidades antigas
        // do contexto da autorização/OpenEntityManagerInView.
        if (!"PENDENTE".equals(alunoTurmaRepository.statusAtual(vinculoId))) {
            throw new ConflitoException("Somente solicitações pendentes podem ser analisadas.");
        }
        if ("APROVADO".equals(novoStatus)) {
            Integer capacidade = turmaRepository.capacidadeAtual(turmaId);
            if (capacidade == null) {
                throw new CapacidadeException("Configure a quantidade de assentos da turma antes de aprovar passageiros.");
            }
            if (alunoTurmaRepository.countByTurmaIdAndStatus(turmaId, "APROVADO") >= capacidade) {
                throw new CapacidadeException("Esta turma está sem vagas disponíveis.");
            }
        }

        AlunoTurma vinculo = alunoTurmaRepository
                .findById(vinculoId)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Solicitação não encontrada."
                        )
                );

        if (!"PENDENTE".equals(vinculo.getStatus())) {
            throw new ConflitoException(
                    "Somente solicitações pendentes podem ser analisadas."
            );
        }

        vinculo.setStatus(novoStatus);
        alunoTurmaRepository.save(vinculo);
        if(eventos!=null)eventos.publishEvent(new EventosDeViagem.Direto("APROVADO".equals(novoStatus)?"SOLICITACAO_APROVADA":"SOLICITACAO_RECUSADA","SOLICITACAO_VAGA",vinculoId,vinculo.getAluno().getId(),null,"VAGA:"+vinculoId+":"+UUID.randomUUID()));
    }

    private void validarCapacidade(Integer capacidade) {
        if (capacidade == null || capacidade <= 0) {
            throw new IllegalArgumentException("Informe uma quantidade inteira e positiva de assentos.");
        }
    }

    @Transactional(readOnly = true)
    public List<SolicitacaoVagaDTO> minhasSolicitacoes(Long alunoId) {
        return alunoTurmaRepository.findByAlunoId(alunoId).stream()
                .filter(v -> v.getTurma() != null && !v.getTurma().isExcluido())
                .map(v -> new SolicitacaoVagaDTO(v.getId(), v.getTurma().getId(), v.getTurma().getNome(), v.getStatus()))
                .toList();
    }

    @Transactional
    public void cancelarSolicitacao(Long vinculoId, Long alunoId) {
        Long turmaId = alunoTurmaRepository.turmaIdDoVinculo(vinculoId)
                .orElseThrow(() -> new IllegalArgumentException("Solicitação não encontrada."));
        turmaRepository.lockById(turmaId)
                .orElseThrow(() -> new IllegalArgumentException("Turma não encontrada."));
        AlunoTurma vinculo = alunoTurmaRepository.findById(vinculoId)
                .orElseThrow(() -> new IllegalArgumentException("Solicitação não encontrada."));
        entityManager.refresh(vinculo);
        if (vinculo.getAluno() == null || !java.util.Objects.equals(alunoId, vinculo.getAluno().getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Solicitação de outro passageiro.");
        }
        if ("CANCELADO".equals(vinculo.getStatus())) return;
        if (!"PENDENTE".equals(vinculo.getStatus())) {
            throw new SolicitacaoConflictException("Somente solicitações pendentes podem ser canceladas.");
        }
        vinculo.setStatus("CANCELADO");
        alunoTurmaRepository.save(vinculo);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public VagasTurmaDTO consultarVagas(Long turmaId) {
        turmaRepository.findById(turmaId)
                .orElseThrow(() -> new IllegalArgumentException("Turma não encontrada."));
        Integer capacidade = turmaRepository.capacidadeAtual(turmaId);
        long ocupados = alunoTurmaRepository.countByTurmaIdAndStatus(turmaId, "APROVADO");
        return new VagasTurmaDTO(capacidade, ocupados,
                capacidade == null ? null : Math.max(0L, capacidade.longValue() - ocupados), capacidade != null);
    }

    private static final java.security.SecureRandom RANDOM_CONVITE = new java.security.SecureRandom();
    private static final String ALFABETO_CONVITE = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private String novoCodigoConvite() {
        for (int tentativa = 0; tentativa < 8; tentativa++) {
            StringBuilder codigo = new StringBuilder(12);
            for (int i = 0; i < 12; i++) {
                codigo.append(ALFABETO_CONVITE.charAt(RANDOM_CONVITE.nextInt(ALFABETO_CONVITE.length())));
            }
            if (turmaRepository.findByCodigoConvite(codigo.toString()).isEmpty()) return codigo.toString();
        }
        throw new ConflitoException("Não foi possível reservar um código de convite. Tente novamente.");
    }

    @Transactional
    public Turma regenerarCodigoConvite(
            Long turmaId
    ) {
        Turma turma = turmaRepository
                .lockById(turmaId)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Turma não encontrada."
                        )
                );

        entityManager.refresh(turma, LockModeType.PESSIMISTIC_WRITE);
        turma.setCodigoConvite(novoCodigoConvite());

        return turmaRepository.save(turma);
    }

    private Turma bloquearTurmaSemViagemAtiva(Long turmaId) {
        Turma turma = turmaRepository.lockById(turmaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Turma não encontrada."));
        entityManager.refresh(turma, LockModeType.PESSIMISTIC_WRITE);
        if (turma.isExcluido()) throw new RecursoNaoEncontradoException("Recurso indisponível.");
        if (viagemRepository.existsByTurmaIdAndStatus(turmaId, "EM_ANDAMENTO")) {
            throw new TurmaComRotaAtivaException("Não é possível alterar vínculos ou excluir turma com viagem em andamento.");
        }
        return turma;
    }

    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value="rotasOtimizadas",allEntries=true)
    public void deletarTurma(Long turmaId) {
        Turma turma=bloquearTurmaSemViagemAtiva(turmaId);
        var hoje=java.time.LocalDate.now(clock);
        turma.setCodigoConvite(null);
        entityManager.flush();
        // Mantém os registros de viagens finalizadas e as presenças históricas.
        entityManager.createNativeQuery("""
            update presencas set status='NAO_VOU'
            where turma_id=:id and data>=:hoje and status not in ('NAO_VOU','LIMPAR')
              and not exists (select 1 from viagem v where v.id=presencas.viagem_id and v.status='FINALIZADA')
            """).setParameter("id",turmaId).setParameter("hoje",hoje).executeUpdate();
        // Mesmo lock da turma protege solicitação, aprovação, publicação e início de viagem.
        entityManager.createNativeQuery("""
            update solicitacoes_embarque set status='CANCELADO', versao=versao+1,
                analisado_em=:agora, analisado_por=:motorista
            where rota_id in (select id from rotas_publicas where turma_id=:id)
              and data_operacao>=:hoje and status in ('PENDENTE','APROVADO')
              and not exists (
                select 1 from viagem v join operacoes_viagem o on o.viagem_id=v.id
                join registros_operacionais r on r.operacao_id=o.id
                where v.turma_id=:id and v.status='FINALIZADA'
                  and v.rota_publica_id=solicitacoes_embarque.rota_id
                  and v.sentido=solicitacoes_embarque.sentido
                  and cast(v.data_criacao as date)=solicitacoes_embarque.data_operacao
                  and r.aluno_id=solicitacoes_embarque.aluno_id and r.revogado=false
              )
            """).setParameter("id",turmaId).setParameter("hoje",hoje)
                .setParameter("agora",clock.instant()).setParameter("motorista",turma.getMotorista().getId()).executeUpdate();
        entityManager.createNativeQuery("""
            update aluno_turma set status='CANCELADO'
            where turma_id=:id and status='PENDENTE' and excluido=false
            """).setParameter("id",turmaId).executeUpdate();
        entityManager.createNativeQuery("""
            update rotas_publicas set ativa=false, publicada=false, versao=versao+1
            where turma_id=:id and (ativa=true or publicada=true)
            """).setParameter("id",turmaId).executeUpdate();
        if(eventos!=null)for(Long aluno:alunoTurmaRepository.idsAprovados(turmaId))
            eventos.publishEvent(new EventosDeViagem.Direto("TURMA_EXCLUIDA","TURMA_EXCLUIDA",turmaId,aluno,null,
                "TURMA_EXCLUIDA:"+turmaId+":"+aluno));
        turmaRepository.delete(turma);
    }

    @Transactional(readOnly=true)
    public List<ViagemRepository.HistoricoConcluido> historicoConcluido(Long turmaId,String uid,Long antes) {
        if(uid==null||antes!=null&&antes<=0) throw new RecursoNaoEncontradoException("Recurso indisponível.");
        var resultado=viagemRepository.historicoConcluido(turmaId,uid,antes==null?Long.MAX_VALUE:antes);
        if(resultado.isEmpty()&&(antes==null||viagemRepository.historicoConcluido(turmaId,uid,Long.MAX_VALUE).isEmpty()))
            throw new RecursoNaoEncontradoException("Recurso indisponível.");
        return resultado;
    }
}
