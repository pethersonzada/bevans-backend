package com.bevans.service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Cache limitado de blocos autenticados pelo SHA-256 do manifesto assinado.
 * Nunca envia um bloco sem comparar seu hash; inclusive se o disco mudar sem
 * alteração observável de metadados. Reinício ou inode/ctime diferente revalida tudo.
 * Chamador mantém a trava de leitura até encerrar o stream.
 */
final class IntegridadeApk {
    static final int BLOCO=128*1024;
    private static final int MAX_ENTRADAS=4;
    private record Identidade(long dev,long ino,long size,Object ctime,Object mtime,int uid,int mode,int nlink){}
    record Selo(long bytes,String sha,Object identidade,byte[][] blocos){}
    static final class Invalido extends IOException { Invalido(){super("Integridade do APK indisponível.");} }
    private final Map<Path,Selo> cache=new LinkedHashMap<>(8,0.75f,true);

    private static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static Identidade identidade(Path p)throws IOException{
        try{
            var a=Files.readAttributes(p,"unix:dev,ino,size,ctime,lastModifiedTime,uid,mode,nlink",LinkOption.NOFOLLOW_LINKS);
            int mode=((Number)a.get("mode")).intValue(),links=((Number)a.get("nlink")).intValue();
            if((mode&0170000)!=0100000||(mode&0022)!=0||links!=1)throw new Invalido();
            return new Identidade(((Number)a.get("dev")).longValue(),((Number)a.get("ino")).longValue(),((Number)a.get("size")).longValue(),a.get("ctime"),a.get("lastModifiedTime"),((Number)a.get("uid")).intValue(),mode,links);
        }catch(UnsupportedOperationException|IllegalArgumentException e){throw new Invalido();}
    }
    private static void ler(FileChannel file,byte[] buffer,int tamanho,long pos)throws IOException{
        ByteBuffer b=ByteBuffer.wrap(buffer,0,tamanho);
        while(b.hasRemaining()){int n=file.read(b,pos+b.position());if(n<=0)throw new Invalido();}
    }
    private static byte[] hash(byte[] b,int n){var d=digest();d.update(b,0,n);return d.digest();}
    synchronized Selo validar(Path p,FileChannel file,long bytes,String sha)throws IOException{
        var id=identidade(p);
        if(bytes<=0||bytes>Integer.MAX_VALUE||id.size!=bytes||file.size()!=bytes)throw new Invalido();
        var antigo=cache.get(p);
        if(antigo!=null&&antigo.bytes==bytes&&antigo.sha.equals(sha)&&antigo.identidade.equals(id))return antigo;
        cache.remove(p);
        var global=digest();byte[] buffer=new byte[BLOCO];
        byte[][] blocos=new byte[(int)((bytes+BLOCO-1)/BLOCO)][];
        for(int i=0;i<blocos.length;i++){
            long pos=(long)i*BLOCO;int n=(int)Math.min(BLOCO,bytes-pos);
            ler(file,buffer,n,pos);global.update(buffer,0,n);blocos[i]=hash(buffer,n);
        }
        if(!HexFormat.of().formatHex(global.digest()).equals(sha)||!id.equals(identidade(p))||file.size()!=bytes)throw new Invalido();
        var selo=new Selo(bytes,sha,id,blocos);
        cache.put(p,selo);
        if(cache.size()>MAX_ENTRADAS)cache.remove(cache.keySet().iterator().next());
        return selo;
    }
    void transferir(FileChannel file,Selo selo,long inicio,long fim,OutputStream out)throws IOException{
        if(inicio<0||fim<inicio||fim>=selo.bytes)throw new Invalido();
        byte[] buffer=new byte[BLOCO];
        for(long pos=inicio;pos<=fim;){
            int indice=(int)(pos/BLOCO);long base=(long)indice*BLOCO;
            int n=(int)Math.min(BLOCO,selo.bytes-base);
            ler(file,buffer,n,base);
            if(!MessageDigest.isEqual(hash(buffer,n),selo.blocos[indice]))throw new Invalido();
            int offset=(int)(pos-base),count=(int)Math.min(n-offset,fim-pos+1);
            out.write(buffer,offset,count);pos+=count;
        }
    }
}
