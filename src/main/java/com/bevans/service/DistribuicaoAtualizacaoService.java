package com.bevans.service;

import com.bevans.repository.UsuarioRepository;
import com.bevans.repository.ExclusaoContaRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Local immutable releases. No URL, identity or filename supplied by clients is trusted. */
@Service
@ConditionalOnProperty(name="app.updates.distribution.enabled",havingValue="true")
public class DistribuicaoAtualizacaoService {
    static final String PREFIX="/atualizacoes/distribuicao/";
    static final String CERT="5d048d46ef4d3c205e94fbde64656192307f70f655f36bb704a8f602142006f8";
    private static final long MAX_APK=2147483647L;
    private final UsuarioRepository usuarios;
    private final ExclusaoContaRepository exclusoes;
    private final Path root;
    private final LeituraDistribuicaoLock leitura;
    private final ObjectMapper json=new ObjectMapper();
    private final Semaphore streams=new Semaphore(4,true);
    private final Set<String> ativos=new HashSet<>();
    private final Map<String,Integer> limites=new HashMap<>();
    private long janela=-1;
    public DistribuicaoAtualizacaoService(UsuarioRepository usuarios,ExclusaoContaRepository exclusoes,
            @Value("${app.updates.distribution.root:/var/lib/bevans/updates}") String root){
        this.usuarios=usuarios;this.exclusoes=exclusoes;this.root=Path.of(root).toAbsolutePath().normalize();
        this.leitura=new LeituraDistribuicaoLock(this.root);
    }
    private static ResponseStatusException erro(HttpStatus s){return new ResponseStatusException(s,"Distribuição indisponível.");}
    private static void exigir(boolean ok){if(!ok)throw erro(HttpStatus.SERVICE_UNAVAILABLE);}
    private static void canal(String c){if(!Set.of("stable","experimental").contains(c))throw erro(HttpStatus.NOT_FOUND);}
    private static void variante(String v){if(!Set.of("arm64","universal").contains(v))throw erro(HttpStatus.NOT_FOUND);}
    private synchronized void limitar(String uid){
        long now=System.currentTimeMillis()/60000;
        if(now!=janela){limites.clear();janela=now;}
        int n=limites.getOrDefault(uid,0);
        if(n>=40||(n==0&&limites.size()>=5000))throw erro(HttpStatus.TOO_MANY_REQUESTS);
        limites.put(uid,n+1);
    }
    private Path arquivo(String... parts) throws IOException{
        Path p=root;
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||!root.toRealPath().equals(root))throw new IOException();
        for(String part:parts){
            if(part==null||!part.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}")||part.equals(".")||part.equals(".."))throw new IOException();
            p=p.resolve(part);
            if(Files.isSymbolicLink(p))throw new IOException();
        }
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||!p.toRealPath().startsWith(root))throw new IOException();
        return p;
    }
    private static byte[] pequeno(Path p,int max)throws IOException{
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(max+1);
            if(bytes.length>max)throw new IOException();
            return bytes;
        }
    }
    public List<String> canais(String uid){
        if(uid==null||uid.isBlank())throw erro(HttpStatus.UNAUTHORIZED);
        limitar(uid);
        if(usuarios.findByFirebaseUid(uid).isEmpty()||exclusoes.existsByFirebaseUid(uid))throw erro(HttpStatus.FORBIDDEN);
        try{
            String grants=new String(pequeno(arquivo("grants.txt"),1048576),java.nio.charset.StandardCharsets.UTF_8);
            var autorizados=new ArrayList<String>();
            for(String c:List.of("stable","experimental"))if(grants.lines().anyMatch(l->l.equals(c+" "+uid)))autorizados.add(c);
            return List.copyOf(autorizados);
        }catch(IOException e){throw erro(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private void acesso(String uid,String c){canal(c);if(!canais(uid).contains(c))throw erro(HttpStatus.FORBIDDEN);}
    private int atual(String c){
        try{
            String s=new String(pequeno(arquivo(c,"current"),32),java.nio.charset.StandardCharsets.US_ASCII).trim();
            if(!s.matches("[1-9][0-9]{0,9}"))throw new IOException();
            return Integer.parseInt(s);
        }catch(IOException|NumberFormatException e){throw erro(HttpStatus.NOT_FOUND);}
    }
    public record Disponivel(String channel,int versionCode){}
    public record Autorizacao(String path,long bytes,String sha256){}
    private record Release(byte[] raw,byte[] signature,JsonNode manifest){}
    private record Artifact(Path path,long bytes,String sha256){}
    private Release release(String c,int v){
        if(v<=0||v!=atual(c))throw erro(HttpStatus.NOT_FOUND);
        String version=Integer.toString(v);
        try{
            byte[] raw=pequeno(arquivo(c,version,"update-manifest.json"),65536);
            byte[] sig=pequeno(arquivo(c,version,"update-manifest.json.sig"),8192);
            String pem=new String(pequeno(arquivo("manifest-public.pem"),8192),java.nio.charset.StandardCharsets.US_ASCII)
                .replace("-----BEGIN PUBLIC KEY-----","").replace("-----END PUBLIC KEY-----","").replaceAll("\\s","");
            var key=KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pem)));
            exigir(key instanceof java.security.interfaces.RSAPublicKey k&&k.getModulus().bitLength()>=2048);
            var verify=Signature.getInstance("SHA256withRSA");verify.initVerify(key);verify.update(raw);
            exigir(verify.verify(Base64.getDecoder().decode(new String(sig,java.nio.charset.StandardCharsets.US_ASCII).trim())));
            JsonNode m=json.readTree(raw);
            exigir(m.path("schema").asInt()==2&&c.equals(m.path("channel").asText())&&m.path("versionCode").isIntegralNumber()
                &&m.path("versionCode").asLong()==v&&"com.bevans.app".equals(m.path("packageName").asText())&&CERT.equals(m.path("certificateSha256").asText()));
            exigir(m.path("artifacts").isArray()&&m.path("artifacts").size()==2);
            var seen=new HashSet<String>();
            for(JsonNode a:m.path("artifacts")){
                String variant=a.path("variant").asText();
                exigir(Set.of("arm64","universal").contains(variant)&&seen.add(variant));
                exigir(path(c,v,variant).equals(a.path("url").asText())&&a.path("bytes").isIntegralNumber()
                    &&a.path("bytes").asLong()>0&&a.path("bytes").asLong()<=MAX_APK&&a.path("sha256").asText().matches("[a-f0-9]{64}"));
                var abis=new HashSet<String>();for(JsonNode abi:a.path("abis"))abis.add(abi.asText());
                exigir(a.path("abis").isArray()&&abis.size()==a.path("abis").size()&&abis.equals(variant.equals("arm64")?Set.of("arm64-v8a"):Set.of("arm64-v8a","armeabi-v7a","x86","x86_64")));
                exigir(Files.size(arquivo(c,version,"bevans-"+variant+".apk"))==a.path("bytes").asLong());
            }
            return new Release(raw,sig,m);
        }catch(IOException|GeneralSecurityException|IllegalArgumentException e){throw erro(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static String path(String c,int v,String variant){return PREFIX+c+"/"+v+"/"+variant+"/apk";}
    private Artifact artifact(String c,int v,String variant,Release r){
        variante(variant);
        try{
            for(JsonNode a:r.manifest.path("artifacts"))if(variant.equals(a.path("variant").asText()))
                return new Artifact(arquivo(c,Integer.toString(v),"bevans-"+variant+".apk"),a.path("bytes").asLong(),a.path("sha256").asText());
        }catch(IOException e){throw erro(HttpStatus.SERVICE_UNAVAILABLE);}
        throw erro(HttpStatus.NOT_FOUND);
    }
    public Disponivel versao(String uid,String c){
        acesso(uid,c);
        try(var lease=leitura.entrar()){int v=atual(c);release(c,v);return new Disponivel(c,v);}
    }
    public byte[] manifesto(String uid,String c,int v,boolean assinatura){
        acesso(uid,c);
        try(var lease=leitura.entrar()){var r=release(c,v);return assinatura?r.signature:r.raw;}
    }
    public Autorizacao autorizar(String uid,String c,int v,String variant){
        acesso(uid,c);
        try(var lease=leitura.entrar()){var a=artifact(c,v,variant,release(c,v));return new Autorizacao(path(c,v,variant),a.bytes,a.sha256);}
    }
    record Intervalo(long start,long end,boolean parcial){}
    static Intervalo intervalo(String range,long size){
        if(range==null)return new Intervalo(0,size-1,false);
        if(!range.matches("bytes=[0-9]{1,10}-[0-9]{0,10}|bytes=-[0-9]{1,10}"))throw erro(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
        String[] parts=range.substring(6).split("-",-1);
        long start,end;
        if(parts[0].isEmpty()){long count=Long.parseLong(parts[1]);if(count==0)throw erro(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);start=Math.max(0,size-count);end=size-1;}
        else{start=Long.parseLong(parts[0]);end=parts[1].isEmpty()?size-1:Math.min(size-1,Long.parseLong(parts[1]));}
        if(start>=size||end<start)throw erro(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
        return new Intervalo(start,end,true);
    }
    private synchronized boolean entrar(String uid){
        if(ativos.contains(uid)||!streams.tryAcquire())return false;
        ativos.add(uid);return true;
    }
    private synchronized void sair(String uid){ativos.remove(uid);streams.release();}
    public void baixar(String uid,String c,int v,String variant,String range,HttpServletResponse response)throws IOException{
        acesso(uid,c);
        if(!entrar(uid))throw erro(HttpStatus.TOO_MANY_REQUESTS);
        try(var lease=leitura.entrar()){
            var a=artifact(c,v,variant,release(c,v));
            try(var file=FileChannel.open(a.path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
                exigir(file.size()==a.bytes);
                var digest=MessageDigest.getInstance("SHA-256");var buffer=ByteBuffer.allocate(65536);
                while(file.read(buffer)>0){buffer.flip();digest.update(buffer);buffer.clear();}
                exigir(HexFormat.of().formatHex(digest.digest()).equals(a.sha256));
                Intervalo i;
                try{i=intervalo(range,a.bytes);}catch(ResponseStatusException e){
                    response.setStatus(416);response.setHeader("Content-Range","bytes */"+a.bytes);return;
                }
                response.setStatus(i.parcial?206:200);
                response.setContentType("application/vnd.android.package-archive");
                response.setHeader("Cache-Control","no-store");
                response.setHeader("Accept-Ranges","bytes");
                response.setHeader("Content-Disposition","attachment; filename=bevans-"+variant+".apk");
                response.setHeader("ETag","\""+a.sha256+"\"");
                if(i.parcial)response.setHeader("Content-Range","bytes "+i.start+"-"+i.end+"/"+a.bytes);
                long rest=i.end-i.start+1;response.setContentLengthLong(rest);file.position(i.start);
                var out=response.getOutputStream();byte[] bytes=new byte[65536];
                while(rest>0){ByteBuffer buf=ByteBuffer.wrap(bytes,0,(int)Math.min(rest,bytes.length));int n=file.read(buf);if(n<=0)throw new EOFException();out.write(bytes,0,n);rest-=n;}
                out.flush();
            }catch(NoSuchAlgorithmException e){throw erro(HttpStatus.SERVICE_UNAVAILABLE);}
        }finally{sair(uid);}
    }
}
