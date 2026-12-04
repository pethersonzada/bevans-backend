package com.bevans.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Política exclusiva da ida privada, com uma pessoa por ponto intermediário. */
final class RefinamentoSequenciaIda {
    private RefinamentoSequenciaIda() {}
    static final int LIMITE_PONTOS = 14;
    record Medida(double total, double distancia, double media, double maximo) {}
    record Candidata(int[] ordem, Medida medida) {}

    static Medida medir(double[] tempos, double[] distancias) {
        if (tempos.length < 3 || tempos.length != distancias.length) throw new IllegalArgumentException("Trechos inválidos.");
        double total = 0, distancia = 0, bordo = 0, soma = 0, maximo = 0;
        for (int i=tempos.length-1;i>=0;i--) {
            double t=tempos[i], d=distancias[i];
            if (!Double.isFinite(t)||!Double.isFinite(d)||t<0||d<0||t>1e8||d>1e8)
                throw new IllegalArgumentException("Trecho inválido.");
            total += t; distancia += d;
            if (i>0) { bordo += t; soma += bordo; maximo = Math.max(maximo,bordo); }
        }
        return new Medida(total, distancia, soma/(tempos.length-1), maximo);
    }

    private static Medida medir(long[][] t,long[][] d,int[] ordem) {
        double total=0, distancia=0, bordo=0, soma=0, maximo=0;
        for(int i=ordem.length-2;i>=0;i--) {
            double trecho=t[ordem[i]][ordem[i+1]]/1000.0;
            total+=trecho; distancia+=d[ordem[i]][ordem[i+1]]/1000.0;
            if(i>0) {bordo+=trecho;soma+=bordo;maximo=Math.max(maximo,bordo);}
        }
        return new Medida(total,distancia,soma/(ordem.length-2),maximo);
    }

    // Menor distância exata na Matrix e segunda opção no envelope de tempo/conforto.
    // Até oito paradas, enumera permutações; acima disso, vizinhança limitada.
    static List<int[]> candidatas(long[][] t,long[][] d,int[] base) {
        if(base.length<4||base.length>LIMITE_PONTOS) return List.of(base);
        int[] economica=OtimizadorParadas.resolver(d,base[0],base[base.length-1],1000);
        var referencia=medir(t,d,base);
        // Filtro conservador: só gasta Directions quando a Matrix aponta
        // ao menos 1% de economia. Pode perder ganhos que só aparecem no Directions.
        if (referencia.distancia() <= 0 ||
                medir(t,d,economica).distancia() > referencia.distancia()*0.99)
            return List.of(base);
        var melhor=new Candidata[]{null};
        if(base.length<=10) {
            enumerar(base.clone(),1,t,d,referencia,base,economica,melhor);
        } else {
            for(int[] semente:List.of(base,economica)) {
                for(int i=1;i<base.length-1;i++) for(int j=i+1;j<base.length-1;j++) {
                    int[] ordem=semente.clone();
                    for(int a=i,b=j;a<b;a++,b--) {int v=ordem[a];ordem[a]=ordem[b];ordem[b]=v;}
                    considerar(ordem,t,d,referencia,base,economica,melhor);
                }
            }
        }
        var resultado=new ArrayList<int[]>();
        resultado.add(base);
        if(!Arrays.equals(base,economica)) resultado.add(economica);
        if(melhor[0]!=null) resultado.add(melhor[0].ordem());
        return List.copyOf(resultado);
    }

    private static void enumerar(int[] ordem,int pos,long[][] t,long[][] d,Medida referencia,int[] base,int[] economica,Candidata[] melhor) {
        if(pos==ordem.length-1) {considerar(ordem,t,d,referencia,base,economica,melhor);return;}
        for(int i=pos;i<ordem.length-1;i++) {
            int v=ordem[pos];ordem[pos]=ordem[i];ordem[i]=v;
            enumerar(ordem,pos+1,t,d,referencia,base,economica,melhor);
            v=ordem[pos];ordem[pos]=ordem[i];ordem[i]=v;
        }
    }

    private static void considerar(int[] ordem,long[][] t,long[][] d,Medida ref,int[] base,int[] economica,Candidata[] melhor) {
        if(Arrays.equals(ordem,base)||Arrays.equals(ordem,economica)) return;
        var m=medir(t,d,ordem);
        if(m.total()>ref.total()+300||m.media()>ref.media()+180||m.maximo()>ref.maximo()+180
                ||m.distancia()>ref.distancia()*0.99) return;
        if(melhor[0]==null||m.distancia()<melhor[0].medida().distancia()
                ||(m.distancia()==melhor[0].medida().distancia()&&m.total()<melhor[0].medida().total()))
            melhor[0]=new Candidata(ordem.clone(),m);
    }

    static int escolher(List<Medida> medidas) {
        var base=medidas.getFirst();
        int melhor=0;
        for(int i=1;i<medidas.size();i++) {
            var m=medidas.get(i);
            if(base.distancia()<=0||m.distancia()>base.distancia()*0.97||
                    m.total()>base.total()+60||m.media()>base.media()+120||m.maximo()>base.maximo()+120) continue;
            var atual=medidas.get(melhor);
            if(m.distancia()<atual.distancia()||(m.distancia()==atual.distancia()&&m.total()<atual.total())) melhor=i;
        }
        return melhor;
    }
}
