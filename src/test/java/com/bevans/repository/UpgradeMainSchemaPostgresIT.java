package com.bevans.repository;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import static org.junit.jupiter.api.Assertions.*;

/** Upgrade completo em PG local, seguido de validate (nao update) de todos os modelos. */
class UpgradeMainSchemaPostgresIT {
    @Test void mainComDadosAceitaMigracoesEMapeamentoSemDdlAutomatico() throws Exception {
        String schema="upgrade_"+UUID.randomUUID().toString().replace("-","");
        String url="jdbc:postgresql://127.0.0.1:55435/bevans_validation?currentSchema="+schema;
        var ds=new DriverManagerDataSource(url,"postgres","local-test-only");
        try(var c=ds.getConnection()){
            try(var s=c.createStatement()){s.execute("create schema "+schema);s.execute("set search_path to "+schema);}
            ScriptUtils.executeSqlScript(c,new FileSystemResource("src/test/resources/sql/main-1a24bb3-schema.sql"));
            ScriptUtils.executeSqlScript(c,new FileSystemResource("scripts/sql/001_viagem_ativa_unica.sql"));
            try(var s=c.createStatement()){
                s.execute("insert into usuarios(id,nome,telefone,email,tipo) values(1,'Legado','fixture-1','fixture@example.invalid','MOTORISTA')");
                s.execute("insert into turmas(id,motorista_id,nome) values(7,1,'Legada')");
                s.execute("insert into aluno_turma(id,turma_id,aluno_id,status) values(11,7,1,'APROVADO')");
                s.execute("insert into viagem(id,turma_id,sentido,status) values(20,7,'IDA','EM_ANDAMENTO')");
                assertEquals("23505",assertThrows(SQLException.class,()->s.execute("insert into viagem(id,turma_id,sentido,status) values(21,7,'VOLTA','EM_ANDAMENTO')")).getSQLState());
            }
            try(var paths=Files.list(Path.of("docs/migrations"))){
                var scripts=paths.filter(p->p.toString().endsWith(".sql")).sorted().toList();
                assertTrue(scripts.size()>=22,"Migrações de uma versão anterior foram removidas.");
                int esperado = 1;
                for(int i=0;i<scripts.size();i++){
                    String nome=scripts.get(i).getFileName().toString();
                    assertTrue(nome.length()>8 && nome.substring(0,3).matches("[0-9]{3}") && (nome.charAt(3)=='-' || nome.charAt(3)=='_') && nome.endsWith(".sql"),"Nome de migração inválido: "+nome);
                    int numero = Integer.parseInt(nome.substring(0,3));
                    // O script 025 de notificações já foi usado na VM, mas está
                    // fora deste Git. A nova migração não pode ocupar esse número.
                    if (esperado == 25 && numero == 26) esperado++;
                    assertEquals(esperado++, numero, "Sequência de migrações interrompida: "+nome);
                }
                for(Path script:scripts)ScriptUtils.executeSqlScript(c,new FileSystemResource(script));
            }
            try(var s=c.createStatement();var rs=s.executeQuery("select t.id,t.capacidade,a.id,v.id,v.iniciada_em from turmas t join aluno_turma a on a.turma_id=t.id join viagem v on v.turma_id=t.id")){
                assertTrue(rs.next());assertEquals(7,rs.getLong(1));assertNull(rs.getObject(2));assertEquals(11,rs.getLong(3));assertEquals(20,rs.getLong(4));assertNull(rs.getObject(5));
            }
            try(var s=c.createStatement()){
                s.execute("insert into excursoes(id,organizador_id,titulo,destino_nome,destino_latitude,destino_longitude,partida_em,criada_em,capacidade) values(99,1,'Evento','Destino',-8,-35,CURRENT_TIMESTAMP+interval '1 day',CURRENT_TIMESTAMP,2)");
                s.execute("insert into credenciais_inscricao_excursao(id,excursao_id,token_hash,expira_em) values(88,99,repeat('a',64),CURRENT_TIMESTAMP+interval '1 day'),(89,99,repeat('b',64),CURRENT_TIMESTAMP+interval '1 day')");
                String inserir="insert into inscricoes_excursao(excursao_id,credencial_id,nome,contato,participante_hash,nome_ponto,latitude,longitude,estado,reserva_valida_ate,consentimento_em) values(99,%d,'Fixture','fixture@example.invalid',repeat('c',64),'Pin',-8,-35,'SOLICITADA',CURRENT_TIMESTAMP+interval '15 minutes',CURRENT_TIMESTAMP)";
                s.executeUpdate(inserir.formatted(88));assertEquals("23505",assertThrows(SQLException.class,()->s.executeUpdate(inserir.formatted(89))).getSQLState());
                s.executeUpdate("update inscricoes_excursao set estado='CANCELADA' where excursao_id=99");assertEquals(1,s.executeUpdate(inserir.formatted(89)));
                assertEquals("23514",assertThrows(SQLException.class,()->s.executeUpdate("update inscricoes_excursao set latitude=91 where excursao_id=99")).getSQLState());
                try(var rs=s.executeQuery("select count(*) from inscricoes_excursao where excursao_id=99 and passageiro_id is null")){
                    assertTrue(rs.next());
                    assertEquals(2,rs.getLong(1));
                }
                assertEquals("23503",assertThrows(SQLException.class,()->s.executeUpdate(
                    "update inscricoes_excursao set passageiro_id=999999 where excursao_id=99"
                )).getSQLState());
                assertEquals(2,s.executeUpdate(
                    "update inscricoes_excursao set passageiro_id=1 where excursao_id=99"
                ));
                String execucao="insert into execucoes_excursao(excursao_id,sentido,estado,iniciada_em,roteiro_json) values(99,'%s','EM_ANDAMENTO',CURRENT_TIMESTAMP,'[]')";
                s.executeUpdate(execucao.formatted("IDA"));assertEquals("23505",assertThrows(SQLException.class,()->s.executeUpdate(execucao.formatted("VOLTA"))).getSQLState());
                s.executeUpdate("update execucoes_excursao set estado='FINALIZADA' where excursao_id=99");assertEquals(1,s.executeUpdate(execucao.formatted("VOLTA")));
                assertEquals("23505",assertThrows(SQLException.class,()->s.executeUpdate(execucao.formatted("IDA"))).getSQLState());
            }
            // A reaplicação da migração de índices não altera os dados nem duplica índices.
            ScriptUtils.executeSqlScript(c,new FileSystemResource("docs/migrations/036-catalogo-cursor-indices.sql"));
            validarPlanosCatalogo(c);
        }
        var factory=new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds);factory.setPackagesToScan("com.bevans.model");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate",
                "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try{factory.afterPropertiesSet();assertNotNull(factory.getObject());}finally{factory.destroy();}
    }

    /** Base descartável e sintética, sem forçar o planner a utilizar índices. */
    private void validarPlanosCatalogo(Connection c) throws SQLException {
        String alfabeto="áàâãäéèêëíìîïóòôõöúùûüçñýÿÁÀÂÃÄÉÈÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑÝŸ";
        String simples="aaaaaeeeeiiiiooooouuuucnyyaaaaaeeeeiiiiooooouuuucnyy";
        try(var s=c.createStatement()){
            s.executeUpdate("insert into turmas(id,motorista_id,nome,turno,capacidade) select g,1,'Fixture','NOITE',12 from generate_series(1000,5999) g");
            s.executeUpdate("""
                insert into rotas_publicas(id,turma_id,nome,cidade,categoria,modo,origem_nome,origem_latitude,origem_longitude,
                    destino_nome,destino_latitude,destino_longitude,campus,publicada,ativa)
                select g,g,'Fixture','Cidade '||(g%20),case when g%3=0 then 'ESCOLAR' else 'UNIVERSITARIA' end,
                    case when g%2=0 then 'FIXA' else 'FLEXIVEL' end,'Terminal',-8,-35,'Campus',-8.3,-36,'Campus Saúde',g%7<>0,true
                from generate_series(1000,5999) g
                """);
            s.executeUpdate("insert into rota_publica_dias(rota_id,dia) select id,'MONDAY' from rotas_publicas");
            s.executeUpdate("insert into aluno_turma(id,turma_id,aluno_id,status) select id,id,1,'APROVADO' from turmas where id>=1000");
            s.executeUpdate("insert into rotas_favoritas(usuario_id,rota_id,ativo) select 1,id,true from rotas_publicas where id%3=0");
            s.execute("analyze turmas");s.execute("analyze rotas_publicas");s.execute("analyze rota_publica_dias");
            s.execute("analyze aluno_turma");s.execute("analyze rotas_favoritas");
            String base="select r.id,t.id,r.nome,m.nome,r.cidade,r.categoria,r.modo,r.origem_nome,r.destino_nome,r.campus,r.regiao,t.turno,r.horario_ida,r.horario_volta,t.capacidade "+
                "from rotas_publicas r join turmas t on t.id=r.turma_id and not t.excluido left join usuarios m on m.id=t.motorista_id "+
                "where r.publicada and r.ativa and t.capacidade is not null and r.id>2000";
            String cidade=" and lower(translate(r.cidade,'"+alfabeto+"','"+simples+"'))='cidade 4'";
            String modo=" and r.categoria='UNIVERSITARIA' and r.modo='FIXA'";
            String turno=" and lower(translate(t.turno,'"+alfabeto+"','"+simples+"'))='noite'";
            String dia=" and exists(select 1 from rota_publica_dias d where d.rota_id=r.id and d.dia='MONDAY')";
            String vagas=" and (select count(*) from aluno_turma a where a.turma_id=t.id and a.status='APROVADO' and not a.excluido)<t.capacidade";
            String texto=" and lower(translate(r.origem_nome,'"+alfabeto+"','"+simples+"')) like '%terminal%'"+
                " and lower(translate(r.destino_nome,'"+alfabeto+"','"+simples+"')) like '%campus%'"+
                " and lower(translate(r.campus,'"+alfabeto+"','"+simples+"')) like '%saude%'";
            String favorito=" and exists(select 1 from rotas_favoritas f where f.rota_id=r.id and f.usuario_id=1 and f.ativo)";
            Map<String,String> consultas=new LinkedHashMap<>();
            consultas.put("cursor",base);consultas.put("cidade_categoria_modo",base+cidade+modo);
            consultas.put("texto_turno_dia_vagas",base+cidade+modo+texto+turno+dia+vagas);
            consultas.put("favoritos",base+favorito+dia+vagas);
            for(var consulta:consultas.entrySet()){
                String sql=consulta.getValue()+" order by r.id limit 21";
                try(var rs=s.executeQuery("EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) "+sql)){
                    assertTrue(rs.next());String plano=rs.getString(1);
                    var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(plano).get(0);
                    assertTrue(json.has("Execution Time"));assertEquals(21,json.path("Plan").path("Actual Rows").asInt());
                    System.out.println("CATALOGO_EXPLAIN "+consulta.getKey()+" "+json.toString());
                }catch(java.io.IOException e){throw new AssertionError("Plano JSON inválido",e);}
            }
            for(String idx:List.of("idx_catalogo_publicadas_id","idx_catalogo_cidade_normalizada_id","idx_catalogo_categoria_modo_id",
                    "idx_catalogo_modo_id","idx_catalogo_turno_normalizado_id","idx_catalogo_dia_rota","idx_catalogo_ocupacao_turma")){
                try(var rs=s.executeQuery("select count(*) from pg_indexes where schemaname=current_schema() and indexname='"+idx+"'")){
                    assertTrue(rs.next());assertEquals(1,rs.getInt(1),idx);
                }
            }
        }
    }
}
