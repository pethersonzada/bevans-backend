package com.bevans.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class OrcamentoMatrizViaria {
    public enum Modalidade { PRIVADA_PORTA_A_PORTA, PUBLICA_FLEXIVEL, EXCURSAO }
    private static final Logger log = LoggerFactory.getLogger(OrcamentoMatrizViaria.class);
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final long limite;
    private final long alerta;
    private static final long TETO_ABSOLUTO_VIAGEM=300;
    @Value("${APP_MAPBOX_DIRECTIONS_GLOBAL_MONTHLY_REQUESTS:18000}") private long directionsMes=18000;
    @Value("${APP_MAPBOX_DIRECTIONS_DAILY_REQUESTS:600}") private long directionsDia=600;
    @Value("${APP_MAPBOX_DIRECTIONS_TRIP_REQUESTS:100}") private long directionsViagem=100;
    @Value("${APP_MAPBOX_DIRECTIONS_TRIP_BONUS_REQUESTS:200}") private long directionsBonus=200;
    @Value("${APP_MAPBOX_MATRIX_DAILY_ELEMENTS:3000}") private long matrixDia=3000;

    public static final class Indisponivel extends ResponseStatusException {
        private final String codigo;
        private final long espera;
        Indisponivel(String codigo,long espera) {
            super(HttpStatus.SERVICE_UNAVAILABLE,"Roteamento viário temporariamente indisponível.");
            this.codigo=codigo;this.espera=espera;
        }
        public String codigo(){return codigo;}
        public long espera(){return espera;}
    }
    private java.sql.Date dia(){return java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC)));}
    private java.sql.Date mes(){return java.sql.Date.valueOf(dia().toLocalDate().withDayOfMonth(1));}
    public long segundosSuspensao(String produto){
        var agora=clock.instant();
        var limites=jdbc.queryForList("SELECT ate FROM mapbox_suspensao WHERE produto=?",java.sql.Timestamp.class,produto);
        return !limites.isEmpty()&&limites.getFirst().toInstant().isAfter(agora)
            ? Math.max(1,java.time.Duration.between(agora,limites.getFirst().toInstant()).toSeconds()+1) : 0;
    }
    private void exigirDisponivel(String produto){
        long espera=segundosSuspensao(produto);
        if(espera>0)throw new Indisponivel("Limite",espera);
    }
    private void reservarDia(String produto,long quantidade,long teto){
        if(teto<1||quantidade>teto)throw new Indisponivel("Orcamento",0);
        var valores=jdbc.queryForList("""
            INSERT INTO consumo_mapbox_diario AS c(dia,produto,quantidade) VALUES (?,?,?)
            ON CONFLICT(dia,produto) DO UPDATE SET quantidade=c.quantidade+EXCLUDED.quantidade
            WHERE c.quantidade+EXCLUDED.quantidade<=? RETURNING quantidade
            """,Long.class,dia(),produto,quantidade,teto);
        if(valores.isEmpty())throw new Indisponivel("Orcamento",0);
    }
    private void reservarDirectionsGlobal(){
        exigirDisponivel("DIRECTIONS");
        if(directionsMes<1)throw new Indisponivel("Orcamento",0);
        var valores=jdbc.queryForList("""
            INSERT INTO consumo_matriz_viaria AS c(mes,modalidade,elementos) VALUES (?,'DIRECTIONS_TOTAL',1)
            ON CONFLICT(mes,modalidade) DO UPDATE SET elementos=c.elementos+1
            WHERE c.elementos<? RETURNING elementos
            """,Long.class,mes(),directionsMes);
        if(valores.isEmpty())throw new Indisponivel("Orcamento",0);
        reservarDia("DIRECTIONS",1,directionsDia);
    }
    /** Sob o lock de turma e na transação que atualiza telemetria. Antes do HTTP. */
    @Transactional(propagation=Propagation.MANDATORY)
    public long reservarNavegacao(Long viagem){
        // Validar antes de somar, inclusive valores extremos de configuração.
        if(directionsViagem<1||directionsViagem>TETO_ABSOLUTO_VIAGEM||
            directionsBonus<0||directionsBonus>TETO_ABSOLUTO_VIAGEM-directionsViagem)
            throw new Indisponivel("ContadorIndisponivel",60);
        long teto=directionsViagem+directionsBonus;
        var agora=java.sql.Timestamp.from(clock.instant());
        var valores=jdbc.queryForList("""
            INSERT INTO mapbox_navegacao AS n(viagem_id,consultas,proxima_consulta_em) VALUES (?,1,?)
            ON CONFLICT(viagem_id) DO UPDATE SET consultas=n.consultas+1,proxima_consulta_em=EXCLUDED.proxima_consulta_em
            WHERE n.consultas<? AND n.proxima_consulta_em<=? RETURNING consultas
            """,Long.class,viagem,java.sql.Timestamp.from(clock.instant().plusSeconds(15)),teto,agora);
        if(valores.isEmpty()){
            Long n=jdbc.queryForObject("SELECT consultas FROM mapbox_navegacao WHERE viagem_id=?",Long.class,viagem);
            boolean esgotado=n!=null&&n>=teto;
            throw new Indisponivel(esgotado?"Orcamento":"EmCurso",esgotado?0:15);
        }
        try{reservarDirectionsGlobal();}
        catch(Indisponivel e){
            // Cota global não encerra a capacidade de navegar nesta viagem.
            // A transação inteira reverte, inclusive a reserva por viagem.
            if("Orcamento".equals(e.codigo()))throw new Indisponivel("OrcamentoGlobal",60);
            throw e;
        }
        long numero=valores.getFirst();
        if(directionsBonus>0&&numero==directionsViagem+1){
            // A transação pode falhar após a reserva; só alertar após commit.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCommit(){
                    log.warn("directions_bonus viagem_id={} consultas={} base={} teto={}",viagem,numero,directionsViagem,teto);
                }
            });
        }
        return numero;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void suspender(String produto,String retryAfter){
        if(!"MATRIX".equals(produto)&&!"DIRECTIONS".equals(produto))throw new IllegalArgumentException("Produto inválido.");
        long segundos=60;
        try{segundos=Long.parseLong(retryAfter);}
        catch(RuntimeException ex){
            try{segundos=java.time.Duration.between(clock.instant(),java.time.ZonedDateTime.parse(retryAfter,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toSeconds()+1;}
            catch(RuntimeException ignorado){}
        }
        var ate=java.sql.Timestamp.from(clock.instant().plusSeconds(Math.max(1,Math.min(86400,segundos))));
        jdbc.update("""
            INSERT INTO mapbox_suspensao AS s(produto,ate) VALUES (?,?)
            ON CONFLICT(produto) DO UPDATE SET ate=GREATEST(s.ate,EXCLUDED.ate)
            """,produto,ate);
    }

    OrcamentoMatrizViaria(JdbcTemplate jdbc, Clock clock,
            @Value("${APP_MAPBOX_MATRIX_MONTHLY_ELEMENTS:90000}") long limite,
            @Value("${APP_MAPBOX_MATRIX_ALERT_PERCENT:80}") int percentual) {
        if (limite < 1 || limite > 100_000_000 || percentual < 1 || percentual > 100)
            throw new IllegalArgumentException("Configuração de orçamento Matrix inválida.");
        this.jdbc = jdbc;
        this.clock = clock;
        this.limite = limite;
        this.alerta = (limite * percentual + 99) / 100;
    }

    /** Contador separado: nesta chave, elementos representa requisições Directions. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 2)
    public void reservarDirectionsVolta(int limiteMensal) {
        reservarDirections("DIRECTIONS_VOLTA", limiteMensal);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 2)
    public void reservarDirectionsIda(int limiteMensal) {
        reservarDirections("DIRECTIONS_IDA", limiteMensal);
    }

    private void reservarDirections(String chave, int limiteMensal) {
        if (limiteMensal < 1) throw new IllegalArgumentException("Orçamento Directions inválido.");
        reservarDirectionsGlobal();
        var mes = java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1));
        var totais = jdbc.queryForList("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos)
                VALUES (?, ?, 1)
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + 1
                WHERE consumo.elementos < ?
                RETURNING elementos
                """, Long.class, mes, chave, limiteMensal);
        if (totais.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Orçamento mensal de refinamento atingido.");
    }

    // A reserva precisa sobreviver a cancelamento, falha HTTP e rollback da viagem.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reservar(Modalidade modalidade, int elementos) {
        if (elementos < 2 || elementos > 625) throw new IllegalArgumentException("Quantidade de elementos inválida.");
        exigirDisponivel("MATRIX");
        var mes = java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1));
        var totais = jdbc.queryForList("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos)
                SELECT ?, 'TOTAL', ? WHERE ? <= ?
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + EXCLUDED.elementos
                WHERE consumo.elementos + EXCLUDED.elementos <= ?
                RETURNING elementos
                """, Long.class, mes, elementos, elementos, limite, limite);
        if (totais.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Orçamento mensal da matriz viária atingido.");
        jdbc.update("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos) VALUES (?, ?, ?)
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + EXCLUDED.elementos
                """, mes, modalidade.name(), elementos);
        reservarDia("MATRIX",elementos,matrixDia);
        long total = totais.getFirst();
        if (total >= alerta && total - elementos < alerta) {
            log.warn("matrix_orcamento mes={} elementos_reservados={} limite={}", mes, total, limite);
        }
    }
}
