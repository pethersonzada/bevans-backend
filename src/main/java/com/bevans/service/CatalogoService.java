package com.bevans.service;

import com.bevans.dto.*;
import com.bevans.model.*;
import com.bevans.repository.*;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CatalogoService {
    private final RotaPublicaRepository rotas;
    private final AlunoTurmaRepository vinculos;
    private final FavoritoRepository favoritos;
    public CatalogoService(RotaPublicaRepository rotas,AlunoTurmaRepository vinculos,FavoritoRepository favoritos){this.rotas=rotas;this.vinculos=vinculos;this.favoritos=favoritos;}
    private String filtro(String s) {
        if(s==null||s.isBlank())return null;
        if(s.length()>160)throw new IllegalArgumentException("Filtro deve ter até 160 caracteres.");return s.trim();
    }
    private Expression<String> normalizar(CriteriaBuilder b,Expression<String> e) {
        // A mesma função e o mesmo alfabeto para campo e parâmetro em H2/PostgreSQL.
        // Traduza também maiúsculas antes de lower: LC_CTYPE=C do PostgreSQL
        // não converte Ô/Á/Ç, mesmo com banco UTF-8.
        return b.lower(b.function("translate",String.class,e,
                b.literal("áàâãäéèêëíìîïóòôõöúùûüçñýÿÁÀÂÃÄÉÈÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑÝŸ"),
                b.literal("aaaaaeeeeiiiiooooouuuucnyyaaaaaeeeeiiiiooooouuuucnyy")));
    }
    private Predicate contem(CriteriaBuilder b,Expression<String> campo,String valor) {
        String escapado=valor.replace("\\","\\\\").replace("%","\\%").replace("_","\\_");
        return b.like(normalizar(b,campo),normalizar(b,b.literal("%"+escapado+"%")),'\\');
    }
    public Specification<RotaPublica> especificacao(FiltroCatalogo f) {
        if(f==null)throw new IllegalArgumentException("Informe os filtros de consulta.");
        String q=filtro(f.q()),cidade=filtro(f.cidade()),destino=filtro(f.destino()),campus=filtro(f.campus()),regiao=filtro(f.regiao()),turno=filtro(f.turno());
        return (r,query,b)->{
            List<Predicate> p=new ArrayList<>();
            p.add(b.isTrue(r.get("publicada")));p.add(b.isTrue(r.get("ativa")));p.add(b.isFalse(r.get("turma").get("excluido")));
            p.add(b.isNotNull(r.get("turma").get("capacidade")));
            if(cidade!=null)p.add(b.equal(normalizar(b,r.get("cidade")),normalizar(b,b.literal(cidade))));
            if(destino!=null)p.add(contem(b,r.get("destinoNome"),destino));
            if(campus!=null)p.add(contem(b,r.get("campus"),campus));
            if(regiao!=null)p.add(contem(b,r.get("regiao"),regiao));
            if(turno!=null)p.add(b.equal(normalizar(b,r.get("turma").get("turno")),normalizar(b,b.literal(turno))));
            if(f.categoria()!=null)p.add(b.equal(r.get("categoria"),f.categoria()));
            if(f.dia()!=null)p.add(b.isMember(f.dia(),r.get("dias")));
            if(q!=null)p.add(b.or(contem(b,r.get("nome"),q),contem(b,r.get("destinoNome"),q),contem(b,r.get("campus"),q),contem(b,r.get("regiao"),q)));
            if(f.somenteComVagas()) {
                Subquery<Long> ocupados=query.subquery(Long.class);Root<AlunoTurma> v=ocupados.from(AlunoTurma.class);
                ocupados.select(b.count(v)).where(b.equal(v.get("turma").get("id"),r.get("turma").get("id")),b.equal(v.get("status"),"APROVADO"),b.isFalse(v.get("excluido")));
                p.add(b.lt(ocupados,r.get("turma").get("capacidade")));
            }
            return b.and(p.toArray(Predicate[]::new));
        };
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PaginaDTO<CatalogoRotaDTO> buscar(FiltroCatalogo f,int pagina,int tamanho) {
        return buscar(f,pagina,tamanho,null,false);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PaginaDTO<CatalogoRotaDTO> buscar(FiltroCatalogo f,int pagina,int tamanho,Long usuarioId,boolean somenteFavoritas) {
        if(pagina<0||pagina>10000||tamanho<1||tamanho>50)throw new IllegalArgumentException("Página deve ser 0..10000 e tamanho 1..50.");
        Specification<RotaPublica> spec=especificacao(f);
        if(somenteFavoritas) {
            if(usuarioId==null)throw new org.springframework.security.access.AccessDeniedException("Sessão inválida.");
            spec=spec.and((r,query,b)->{
                Subquery<Long> sub=query.subquery(Long.class);Root<FavoritoRota> favorito=sub.from(FavoritoRota.class);
                sub.select(favorito.get("id")).where(b.equal(favorito.get("usuario").get("id"),usuarioId),b.equal(favorito.get("rota").get("id"),r.get("id")),b.isTrue(favorito.get("ativo")));
                return b.exists(sub);
            });
        }
        Page<RotaPublica> page=rotas.findAll(spec,PageRequest.of(pagina,tamanho,Sort.by(Sort.Direction.ASC,"id")));
        List<Long> ids=page.getContent().stream().map(r->r.getTurma().getId()).toList();
        Map<Long,Long> ocupacao=ids.isEmpty()?Map.of():vinculos.ocupacaoDasTurmas(ids).stream().collect(Collectors.toMap(AlunoTurmaRepository.OcupacaoTurma::getTurmaId,AlunoTurmaRepository.OcupacaoTurma::getOcupados));
        Set<Long> favoritas=usuarioId==null||page.isEmpty()?Set.of():favoritos.findByUsuarioIdAndAtivoTrueAndRotaIdIn(usuarioId,page.getContent().stream().map(RotaPublica::getId).toList())
                .stream().map(fav->fav.getRota().getId()).collect(Collectors.toSet());
        List<CatalogoRotaDTO> itens=page.getContent().stream().map(r->{
            Turma t=r.getTurma();long usados=ocupacao.getOrDefault(t.getId(),0L);Integer cap=t.getCapacidade();
            return new CatalogoRotaDTO(r.getId(),t.getId(),r.getNome(),t.getMotorista()==null?null:t.getMotorista().getNome(),r.getCidade(),r.getCategoria(),r.getModo(),
                    r.getDestinoNome(),r.getCampus(),r.getRegiao(),t.getTurno(),r.getDias().stream().sorted().toList(),r.getHorarioIda(),r.getHorarioVolta(),
                    new VagasTurmaDTO(cap,usados,cap==null?null:Math.max(0L,cap.longValue()-usados),cap!=null),favoritas.contains(r.getId()));
        }).toList();
        return new PaginaDTO<>(itens,page.getTotalElements(),page.getNumber(),page.getSize(),page.getTotalPages());
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    // Projeção escalar: nenhuma entidade ou coleção lazy é hidratada por item.
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public CursorCatalogoDTO buscarCursor(FiltroCatalogo f,String origem,ModoRota modo,Long cursor,int tamanho,
                                          Long usuarioId,boolean somenteFavoritas) {
        if(cursor!=null&&cursor<=0||tamanho<1||tamanho>50)throw new IllegalArgumentException("Cursor positivo e tamanho 1..50.");
        String origemNormalizada=filtro(origem);
        CriteriaBuilder b=em.getCriteriaBuilder();
        CriteriaQuery<jakarta.persistence.Tuple> query=b.createTupleQuery();
        Root<RotaPublica> r=query.from(RotaPublica.class);
        Join<RotaPublica,Turma> t=r.join("turma");
        Join<Turma,Usuario> m=t.join("motorista",JoinType.LEFT);
        List<Predicate> p=new ArrayList<>();
        p.add(especificacao(f).toPredicate(r,query,b));
        if(cursor!=null)p.add(b.greaterThan(r.<Long>get("id"),cursor));
        if(origemNormalizada!=null)p.add(contem(b,r.get("origemNome"),origemNormalizada));
        if(modo!=null)p.add(b.equal(r.get("modo"),modo));
        if(somenteFavoritas) {
            if(usuarioId==null)throw new org.springframework.security.access.AccessDeniedException("Sessão inválida.");
            Subquery<Long> sub=query.subquery(Long.class);Root<FavoritoRota> fav=sub.from(FavoritoRota.class);
            sub.select(fav.get("id")).where(b.equal(fav.get("usuario").get("id"),usuarioId),
                b.equal(fav.get("rota").get("id"),r.get("id")),b.isTrue(fav.get("ativo")));
            p.add(b.exists(sub));
        }
        query.multiselect(r.get("id"),t.get("id"),r.get("nome"),m.get("nome"),r.get("cidade"),r.get("categoria"),
            r.get("modo"),r.get("origemNome"),r.get("destinoNome"),r.get("campus"),r.get("regiao"),t.get("turno"),
            r.get("horarioIda"),r.get("horarioVolta"),t.get("capacidade"));
        query.where(b.and(p.toArray(Predicate[]::new))).orderBy(b.asc(r.get("id")));
        var encontrados=em.createQuery(query).setMaxResults(tamanho+1).getResultList();
        if(encontrados.isEmpty())return new CursorCatalogoDTO(List.of(),null);
        boolean mais=encontrados.size()>tamanho;
        var linhas=encontrados.subList(0,Math.min(tamanho,encontrados.size()));
        List<Long> ids=linhas.stream().map(v->v.get(0,Long.class)).toList();
        List<Long> turmas=linhas.stream().map(v->v.get(1,Long.class)).toList();
        Map<Long,Long> ocupacao=vinculos.ocupacaoDasTurmas(turmas).stream()
            .collect(Collectors.toMap(AlunoTurmaRepository.OcupacaoTurma::getTurmaId,AlunoTurmaRepository.OcupacaoTurma::getOcupados));
        Map<Long,List<java.time.DayOfWeek>> dias=rotas.diasDasRotas(ids).stream().collect(Collectors.groupingBy(
            RotaPublicaRepository.DiaRota::getRotaId,Collectors.mapping(RotaPublicaRepository.DiaRota::getDia,Collectors.toList())));
        Set<Long> favoritas=usuarioId==null?Set.of():new HashSet<>(favoritos.idsFavoritos(usuarioId,ids));
        List<CursorCatalogoDTO.Item> itens=linhas.stream().map(v->{
            Long id=v.get(0,Long.class),turma=v.get(1,Long.class);Integer cap=v.get(14,Integer.class);
            long usados=ocupacao.getOrDefault(turma,0L);
            return new CursorCatalogoDTO.Item(id,turma,v.get(2,String.class),v.get(3,String.class),v.get(4,String.class),
                v.get(5,CategoriaRota.class),v.get(6,ModoRota.class),v.get(7,String.class),v.get(8,String.class),
                v.get(9,String.class),v.get(10,String.class),v.get(11,String.class),
                dias.getOrDefault(id,List.of()).stream().sorted().toList(),v.get(12,java.time.LocalTime.class),v.get(13,java.time.LocalTime.class),
                new VagasTurmaDTO(cap,usados,cap==null?null:Math.max(0L,cap.longValue()-usados),cap!=null),favoritas.contains(id));
        }).toList();
        return new CursorCatalogoDTO(itens,mais?ids.get(ids.size()-1):null);
    }
}
