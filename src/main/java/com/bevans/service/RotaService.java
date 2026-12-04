
package com.bevans.service;

import com.bevans.exception.RecursoNaoEncontradoException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.model.Endereco;
import com.bevans.model.Presenca;
import com.bevans.model.Turma;
import com.bevans.model.Usuario;
import com.bevans.repository.EnderecoRepository;
import com.bevans.repository.PresencaRepository;
import com.bevans.repository.TurmaRepository;

@Service
public class RotaService {

    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private PlanejamentoLogistico planejamento;
    private final PresencaRepository presencaRepository;
    private final TurmaRepository turmaRepository;
    private org.springframework.beans.factory.ObjectProvider<ColetaPrivadaService> coletas;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private java.time.Clock clock;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<OperacaoService> operacoes;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.bevans.repository.RotaPublicaRepository publicas;
    @org.springframework.beans.factory.annotation.Autowired
    public RotaService(PresencaRepository p,TurmaRepository t,EnderecoRepository e,org.springframework.beans.factory.ObjectProvider<ColetaPrivadaService> c){this(p,t,e);coletas=c;}

    public RotaService(
            PresencaRepository presencaRepository,
            TurmaRepository turmaRepository,
            EnderecoRepository enderecoRepository
    ) {
        this.presencaRepository = presencaRepository;
        this.turmaRepository = turmaRepository;
    }

    private boolean coordenadasValidas(
            Double latitude,
            Double longitude
    ) {
        return latitude != null
                && longitude != null
                && Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90
                && latitude <= 90
                && longitude >= -180
                && longitude <= 180
                && !(latitude == 0.0 && longitude == 0.0);
    }

    private boolean presencaValidaParaSentido(
            String status,
            String sentido
    ) {
        if (status == null || sentido == null) {
            return false;
        }

        String st = status.trim().toUpperCase();
        String sen = sentido.trim().toUpperCase();

        if ("AMBOS".equals(st)
                || "IDA_VOLTA".equals(st)
                || "CONFIRMADO".equals(st)
                || "VOU".equals(st)
                || "PRESENTE".equals(st)) {
            return true;
        }

        if ("IDA".equals(sen)
                && ("IDA".equals(st)
                || "SO_IDA".equals(st))) {
            return true;
        }

        if ("VOLTA".equals(sen)
                && ("VOLTA".equals(st)
                || "SO_VOLTA".equals(st))) {
            return true;
        }

        return st.equals(sen);
    }

    private Endereco obterEnderecoPorSentido(
            Presenca presenca,
            boolean isVolta
    ) {
        // Cada sentido utiliza seu próprio endereço.
        Endereco endereco = isVolta
                ? presenca.getEnderecoVolta()
                : presenca.getEnderecoIda();

        if (endereco != null) {
            return endereco;
        }

        // Fallback somente para registros históricos
        // que ainda não possuem endereços por sentido.
        if (presenca.getTurma() == null) {
            return presenca.getEndereco();
        }

        return null;
    }

    @Async("orToolsExecutor")
    public CompletableFuture<List<PassageiroRotaDTO>>
    otimizarRota(
            String sentido,
            Long turmaId
    ) {
        if (sentido == null
                || (!sentido.equalsIgnoreCase("IDA")
                && !sentido.equalsIgnoreCase("VOLTA"))) {
            throw new IllegalArgumentException(
                    "Sentido inválido. Informe IDA ou VOLTA."
            );
        }

        if (turmaId == null) {
            throw new IllegalArgumentException(
                    "O ID da turma é obrigatório."
            );
        }

        boolean isVolta =
                sentido.equalsIgnoreCase("VOLTA");
        if(operacoes!=null&&operacoes.getIfAvailable()!=null){var salva=operacoes.getObject().rotaAtiva(turmaId,isVolta?"VOLTA":"IDA");if(salva!=null)return CompletableFuture.completedFuture(salva);}
        return CompletableFuture.completedFuture(planejarPrivada(sentido,turmaId));
    }

    public List<PassageiroRotaDTO> planejarPrivada(String sentido,Long turmaId) {
        return planejarPrivada(sentido,turmaId,true);
    }

    public List<PassageiroRotaDTO> planejarPrivada(String sentido, Long turmaId, boolean custoViario) {
        return pontosPrivados(sentido, turmaId, custoViario, true);
    }

    List<PassageiroRotaDTO> pontosPrivados(String sentido, Long turmaId, boolean custoViario, boolean ordenar) {
        if(!"IDA".equalsIgnoreCase(sentido)&&!"VOLTA".equalsIgnoreCase(sentido))throw new IllegalArgumentException("Informe IDA ou VOLTA.");
        boolean isVolta="VOLTA".equalsIgnoreCase(sentido);
        var coleta=coletas==null?null:coletas.getIfAvailable();
        if(coleta!=null&&coleta.usaParadas(turmaId,isVolta?"VOLTA":"IDA"))return
                coleta.roteiroPartida(turmaId,isVolta?"VOLTA":"IDA",false).stream().flatMap(p->p.passageiros().stream()).toList();

        // 1. Buscar a turma.

        Turma turma = turmaRepository.findById(turmaId)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Turma não encontrada."
                        )
                );

        Usuario motorista = turma.getMotorista();

        if (motorista == null) {
            throw new IllegalArgumentException(
                    "Esta turma não possui motorista associado."
            );
        }

        // 2. Buscar presenças apenas da turma selecionada.

        LocalDate hoje=clock==null?LocalDate.now(ZoneId.of("America/Recife")):LocalDate.now(clock);

        List<Presenca> presencasDoDia =
                presencaRepository.findByDataAndTurmaId(
                        hoje,
                        turmaId
                );

        List<PassageiroRotaDTO> passageirosDTO =
                new ArrayList<>();

        List<Double> latsList = new ArrayList<>();
        List<Double> lonsList = new ArrayList<>();

        // 3. Definir a origem cadastrada para a turma.

        Double origemLat = turma.getOrigemLatitude();
        Double origemLon = turma.getOrigemLongitude();

        if (!coordenadasValidas(origemLat, origemLon)) {
            origemLat = motorista.getLatitude();
            origemLon = motorista.getLongitude();
        }

        if (!coordenadasValidas(origemLat, origemLon)) {
            throw new IllegalArgumentException(
                    "A turma não possui coordenadas de origem "
                    + "válidas e o motorista não possui "
                    + "localização disponível."
            );
        }

        latsList.add(origemLat);
        lonsList.add(origemLon);

        // 4. Filtrar passageiros pelo sentido da viagem.

        for (Presenca presenca : presencasDoDia.stream()
                .filter(p -> p.getUsuario() != null && p.getUsuario().getId() != null)
                .sorted(java.util.Comparator.comparing(p -> p.getUsuario().getId())).toList()) {

            if (presenca.getUsuario() == null
                    || presenca.getStatus() == null) {
                continue;
            }

            if (!presencaValidaParaSentido(
                    presenca.getStatus(),
                    sentido
            )) {
                continue;
            }

            Usuario aluno = presenca.getUsuario();

            // 5. Selecionar o endereço correspondente.
            // IDA: embarque.
            // VOLTA: desembarque.

            Endereco enderecoEscolhido =
                    obterEnderecoPorSentido(
                            presenca,
                            isVolta
                    );

            if (enderecoEscolhido == null
                    || enderecoEscolhido.getUsuario() == null
                    || aluno.getId() == null
                    || !aluno.getId().equals(enderecoEscolhido.getUsuario().getId())) {
                throw pontoInvalido(sentido);
            }

            Double latFinal =
                    enderecoEscolhido.getLatitude();

            Double lonFinal =
                    enderecoEscolhido.getLongitude();

            // Endereços inválidos não entram na rota.
            // Nunca substituir pelo endereço de outro sentido.

            if (!coordenadasValidas(
                    latFinal,
                    lonFinal
            )) {
                throw pontoInvalido(sentido);
            }

            passageirosDTO.add(
                    new PassageiroRotaDTO(
                            aluno.getId(),
                            aluno.getNome(),
                            latFinal,
                            lonFinal
                    )
            );

            latsList.add(latFinal);
            lonsList.add(lonFinal);
        }

        // 7. Validar destino da turma.

        Double destinoLat = turma.getDestinoLatitude();
        Double destinoLon = turma.getDestinoLongitude();

        if (!coordenadasValidas(
                destinoLat,
                destinoLon
        )) {
            throw new IllegalArgumentException(
                    "A turma não possui coordenadas de "
                    + "destino válidas."
            );
        }

        // 6. Nenhum passageiro confirmado para este sentido.

        if (passageirosDTO.isEmpty()) {
            return List.of();
        }

        latsList.add(destinoLat);
        lonsList.add(destinoLon);

        // 8. Converter coordenadas em arrays.

        int n = latsList.size();

        double[] lats = new double[n];
        double[] lons = new double[n];

        for (int i = 0; i < n; i++) {
            lats[i] = latsList.get(i);
            lons[i] = lonsList.get(i);
        }

        if (!ordenar) return List.copyOf(passageirosDTO);
        int inicio = isVolta ? n - 1 : 0;
        int fim = isVolta ? 0 : n - 1;
        var identidades = new ArrayList<String>(n);
        identidades.add("");
        for (var p : passageirosDTO) identidades.add("INDIVIDUAL:null:" + List.of(p.getId()));
        identidades.add("");
        int[] ordem = planejamento == null
                ? OtimizadorParadas.resolver(OtimizadorParadas.geodesica(lats, lons), inicio, fim, 2000)
                : planejamento.ordenar(lats, lons, inicio, fim,
                        OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA, custoViario, identidades, isVolta, true);
        return java.util.Arrays.stream(ordem).filter(i -> i != inicio && i != fim)
                .mapToObj(i -> passageirosDTO.get(i - 1)).toList();
    }

    private org.springframework.web.server.ResponseStatusException pontoInvalido(String sentido) {
        return new com.bevans.exception.ConflitoOperacionalException("PONTO_INVALIDO",
                "Há passageiro confirmado sem endereço próprio e coordenadas válidas para "+sentido.toUpperCase(java.util.Locale.ROOT)+". Revise o ponto ou a presença antes de iniciar.");
    }
}
