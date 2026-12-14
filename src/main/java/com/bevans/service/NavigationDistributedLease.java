package com.bevans.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Lease curto por viagem e recibo de intenção, em PostgreSQL.
 * Não guarda a resposta Mapbox, endereço ou coordenada em claro. O recibo
 * impede reenviar o mesmo pedido em outra instância após sucesso/incerteza.
 * A geometria em memória continua sujeita a revalidação de autorização.
 */
@Service
final class NavigationDistributedLease {
    private final JdbcTemplate jdbc;
    private final boolean ativo;
    private final boolean excursao;
    @org.springframework.beans.factory.annotation.Autowired
    NavigationDistributedLease(JdbcTemplate jdbc,
            @Value("${APP_MAPBOX_DIRECTIONS_DISTRIBUTED_LEASE_ENABLED:true}") boolean ativo){
        this(jdbc,ativo,false);
    }
    private NavigationDistributedLease(JdbcTemplate jdbc,boolean ativo,boolean excursao){
        this.jdbc=jdbc;this.ativo=ativo;this.excursao=excursao;
    }
    NavigationDistributedLease paraExcursao(){return new NavigationDistributedLease(jdbc,ativo,true);}
    boolean habilitado(){return ativo;}
    private String sql(String texto){return excursao?texto.replace("mapbox_directions_","mapbox_excursao_directions_").replace("viagem_id","execucao_id"):texto;}
    record Ticket(Long viagem,UUID titular,UUID requestId,String fingerprint){
        @Override public String toString(){return "TicketDirections[dados privados]";}
    }
    enum Estado { ADQUIRIDO, EM_CURSO, REPLAY_INDISPONIVEL }
    record Aquisicao(Estado estado,Ticket ticket){}
    // Identidade imutável, inclusive em cache quente e entre instâncias.
    // A autorização e a validação do roteiro acontecem antes deste método.
    boolean registrarIdentidade(Long viagem,UUID id,String fingerprint){
        if(!ativo||id==null)return true;
        jdbc.update(sql("""
            DELETE FROM mapbox_directions_identidade WHERE ctid IN
                (SELECT ctid FROM mapbox_directions_identidade WHERE vence<=clock_timestamp() LIMIT 256)
            """));
        return !jdbc.queryForList(sql("""
            INSERT INTO mapbox_directions_identidade AS i(viagem_id,request_id,fingerprint,vence)
                VALUES(?,?,?,clock_timestamp()+interval '5 minutes')
            ON CONFLICT(viagem_id,request_id) DO UPDATE
                SET fingerprint=EXCLUDED.fingerprint,
                    vence=CASE WHEN i.vence<=clock_timestamp() THEN EXCLUDED.vence ELSE i.vence END
                WHERE i.fingerprint=EXCLUDED.fingerprint OR i.vence<=clock_timestamp()
            RETURNING viagem_id
            """),Long.class,viagem,id,fingerprint).isEmpty();
    }
    Aquisicao adquirir(Long viagem,UUID requestId,String fingerprint){
        if(!ativo)return new Aquisicao(Estado.ADQUIRIDO,null);
        // Limpeza limitada por índice. As linhas vencidas nunca são consultadas.
        jdbc.update(sql("""
            DELETE FROM mapbox_directions_recibo WHERE ctid IN
                (SELECT ctid FROM mapbox_directions_recibo WHERE vence<=clock_timestamp() LIMIT 256)
            """));
        jdbc.update(sql("""
            DELETE FROM mapbox_directions_lease WHERE ctid IN
                (SELECT ctid FROM mapbox_directions_lease WHERE vence<=clock_timestamp() LIMIT 256)
            """));
        UUID titular=UUID.randomUUID();
        int reservou=jdbc.update(sql("""
            INSERT INTO mapbox_directions_lease(viagem_id,titular,vence)
                VALUES(?,?,clock_timestamp()+interval '30 seconds')
            ON CONFLICT(viagem_id) DO UPDATE SET titular=EXCLUDED.titular,vence=EXCLUDED.vence
                WHERE mapbox_directions_lease.vence<=clock_timestamp()
            """),viagem,titular);
        if(reservou!=1)return new Aquisicao(Estado.EM_CURSO,null);
        var ticket=new Ticket(viagem,titular,requestId,fingerprint);
        try{
            if(requestId!=null){
                int novo=jdbc.update(sql("""
                    INSERT INTO mapbox_directions_recibo(viagem_id,request_id,fingerprint,titular,vence)
                        VALUES(?,?,?,?,clock_timestamp()+interval '5 minutes')
                    ON CONFLICT(viagem_id,request_id,fingerprint) DO UPDATE SET titular=EXCLUDED.titular,vence=EXCLUDED.vence
                        WHERE mapbox_directions_recibo.vence<=clock_timestamp()
                    """),viagem,requestId,fingerprint,titular);
                if(novo!=1){
                    liberar(ticket,false);
                    return new Aquisicao(Estado.REPLAY_INDISPONIVEL,null);
                }
            }
            return new Aquisicao(Estado.ADQUIRIDO,ticket);
        }catch(RuntimeException e){liberar(ticket,false);throw e;}
    }
    boolean vigente(Ticket t){
        if(t==null)return true;
        return Boolean.TRUE.equals(jdbc.queryForObject(sql("""
            SELECT EXISTS(SELECT 1 FROM mapbox_directions_lease
                WHERE viagem_id=? AND titular=? AND vence>clock_timestamp())
            """),Boolean.class,t.viagem(),t.titular()));
    }
    void liberar(Ticket t,boolean removerRecibo){
        if(t==null)return;
        try{
            if(removerRecibo&&t.requestId()!=null)jdbc.update(sql("""
                DELETE FROM mapbox_directions_recibo
                    WHERE viagem_id=? AND request_id=? AND fingerprint=? AND titular=?
                """),t.viagem(),t.requestId(),t.fingerprint(),t.titular());
        }finally{
            jdbc.update(sql("DELETE FROM mapbox_directions_lease WHERE viagem_id=? AND titular=?"),t.viagem(),t.titular());
        }
    }
    static String fingerprint(Long viagem,long revisao,int inicio,int fim,MapboxGateway.Tentativa tentativa,
            com.bevans.controller.MapboxGatewayController.Origem origem){
        // Hash do pedido recebido, não da telemetria mutável utilizada no fallback.
        // Revisão e janela identificam os destinos oficiais verificados pelo servidor.
        String entrada=viagem+"|"+revisao+"|"+inicio+"|"+fim+"|"+tentativa+"|"+
            (origem==null?"ausente":numero(origem.latitude())+"|"+numero(origem.longitude())+"|"+
            numero(origem.accuracy())+"|"+numero(origem.heading())+"|"+numero(origem.speed())+"|"+origem.observadoEm());
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(entrada.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 indisponível",e);}
    }
    private static String numero(Double n){return n==null?"null":Double.toHexString(n);}
}
