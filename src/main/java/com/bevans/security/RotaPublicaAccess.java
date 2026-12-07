package com.bevans.security;
import com.bevans.repository.RotaPublicaRepository;
import org.springframework.stereotype.Component;
@Component("rotasPublicasAccess")
public class RotaPublicaAccess {
    private final RotaPublicaRepository rotas;
    private final AccessPolicy access;
    public RotaPublicaAccess(RotaPublicaRepository rotas, AccessPolicy access) {this.rotas=rotas;this.access=access;}
    public boolean own(Long id) {
        if(id==null)return false;
        var rota=rotas.findById(id);
        if(rota.isEmpty()||rota.get().getTurma()==null){
            // Permite à política reconhecer a exclusão sem autorizar a rota.
            rotas.turmaIdEscalar(id).ifPresent(access::driverOfTurma);
            return false;
        }
        return access.driverOfTurma(rota.get().getTurma().getId());
    }
    public boolean canRead(Long id) {
        if(id==null)return false;
        var rota=rotas.findById(id);
        if(rota.isEmpty()||rota.get().getTurma()==null||rota.get().getTurma().isExcluido()){
            rotas.turmaIdEscalar(id).ifPresent(access::canReadTurma);
            return false;
        }
        var r=rota.get();
        return (r.getPublicada()&&r.getAtiva())||access.driverOfTurma(r.getTurma().getId());
    }
}
