package com.bevans.service;
import com.bevans.repository.*;
import com.bevans.model.Usuario;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DistribuicaoAtualizacaoServiceTest {
    @TempDir Path root;
    UsuarioRepository users=mock(UsuarioRepository.class);
    ExclusaoContaRepository deleted=mock(ExclusaoContaRepository.class);
    DistribuicaoAtualizacaoService service;
    KeyPair key;
    byte[] apk={1,2,3,4,5};
    @BeforeEach void setup()throws Exception{
        when(users.findByFirebaseUid("a")).thenReturn(Optional.of(new Usuario()));
        when(users.findByFirebaseUid("b")).thenReturn(Optional.of(new Usuario()));
        Files.writeString(root.resolve("grants.txt"),"stable a\nexperimental b\n");
        Files.createFile(root.resolve("read.lock"));
        var generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);key=generator.generateKeyPair();
        Files.writeString(root.resolve("manifest-public.pem"),Base64.getEncoder().encodeToString(key.getPublic().getEncoded()));
        criar("stable");criar("experimental");
        service=new DistribuicaoAtualizacaoService(users,deleted,root.toString());
    }
    void criar(String channel)throws Exception{
        Path c=Files.createDirectory(root.resolve(channel)),v=Files.createDirectory(c.resolve("42"));
        Files.writeString(c.resolve("current"),"42\n");
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(apk));
        var artifacts=new ArrayList<Map<String,Object>>();
        for(String variant:List.of("arm64","universal")){
            Files.write(v.resolve("bevans-"+variant+".apk"),apk);
            artifacts.add(Map.of("variant",variant,"abis",variant.equals("arm64")?List.of("arm64-v8a"):List.of("arm64-v8a","armeabi-v7a","x86","x86_64"),
               "bytes",apk.length,"sha256",digest,"url","/atualizacoes/distribuicao/"+channel+"/42/"+variant+"/apk"));
        }
        byte[] raw=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(Map.of("schema",2,"channel",channel,"versionCode",42,"packageName","com.bevans.app","certificateSha256",DistribuicaoAtualizacaoService.CERT,"artifacts",artifacts));
        var signer=Signature.getInstance("SHA256withRSA");signer.initSign(key.getPrivate());signer.update(raw);
        Files.write(v.resolve("update-manifest.json"),raw);Files.writeString(v.resolve("update-manifest.json.sig"),Base64.getEncoder().encodeToString(signer.sign()));
    }
    void status(int expected,org.junit.jupiter.api.function.Executable f){assertEquals(expected,assertThrows(ResponseStatusException.class,f).getStatusCode().value());}
    @Test void autorizaContaAtivaCanalERevogaImediatamente()throws Exception{
        status(401,()->service.versao(null,"stable"));status(403,()->service.versao("x","stable"));
        status(403,()->service.versao("a","experimental"));assertEquals(42,service.versao("b","experimental").versionCode());
        assertEquals(42,service.versao("a","stable").versionCode());
        Files.writeString(root.resolve("grants.txt"),"experimental b\n");status(403,()->service.autorizar("a","stable",42,"arm64"));
        when(deleted.existsByFirebaseUid("b")).thenReturn(true);status(403,()->service.versao("b","experimental"));
    }
    @Test void rangeEArquivoCorreto()throws Exception{
        var r=new MockHttpServletResponse();service.baixar("a","stable",42,"arm64","bytes=2-",r);
        assertEquals(206,r.getStatus());assertEquals("bytes 2-4/5",r.getHeader("Content-Range"));assertArrayEquals(new byte[]{3,4,5},r.getContentAsByteArray());
        var invalid=new MockHttpServletResponse();service.baixar("a","stable",42,"arm64","bytes=9-",invalid);assertEquals(416,invalid.getStatus());
        status(404,()->service.autorizar("a","stable",41,"arm64"));status(404,()->service.autorizar("a","../stable",42,"arm64"));
        status(404,()->service.autorizar("a","stable",42,"../arm64"));
    }
    @Test void cacheQuenteNaoServeArquivoAdulteradoComMtimeRestaurado()throws Exception{
        var r=new MockHttpServletResponse();service.baixar("a","stable",42,"arm64","bytes=0-1",r);
        assertArrayEquals(new byte[]{1,2},r.getContentAsByteArray());
        Path p=root.resolve("stable/42/bevans-arm64.apk");var mtime=Files.getLastModifiedTime(p);
        Files.write(p,new byte[]{9,2,3,4,5});Files.setLastModifiedTime(p,mtime);
        status(503,()->service.baixar("a","stable",42,"arm64","bytes=0-1",new MockHttpServletResponse()));
    }
    @Test void manifestoAdulteradoEApkIncorreto()throws Exception{
        Path v=root.resolve("stable/42");
        Files.write(v.resolve("bevans-arm64.apk"),new byte[]{0,2,3,4,5});
        status(503,()->service.baixar("a","stable",42,"arm64",null,new MockHttpServletResponse()));
        Files.writeString(v.resolve("update-manifest.json"),"{}");
        status(503,()->service.versao("a","stable"));
    }
    @Test void limpezaExclusivaImpedeAberturaEReadLockAusenteFalhaFechado()throws Exception{
        try(var file=java.nio.channels.FileChannel.open(root.resolve("read.lock"),StandardOpenOption.WRITE);
            var locked=file.lock()){
            status(503,()->service.versao("a","stable"));
            status(503,()->service.baixar("a","stable",42,"arm64","bytes=1-",new MockHttpServletResponse()));
        }
        var response=new MockHttpServletResponse();
        service.baixar("a","stable",42,"arm64","bytes=1-",response);
        assertEquals(206,response.getStatus());
        Files.delete(root.resolve("read.lock"));
        status(503,()->service.autorizar("a","stable",42,"arm64"));
    }
    @Test void quatroStreamsLimiteRevogacaoETravaPython()throws Exception{
        for(String uid:List.of("c","d","e","f"))when(users.findByFirebaseUid(uid)).thenReturn(Optional.of(new Usuario()));
        Files.writeString(root.resolve("grants.txt"),"stable a\nstable c\nstable d\nstable e\nstable f\n");
        var entered=new java.util.concurrent.CountDownLatch(4);
        var finish=new java.util.concurrent.CountDownLatch(1);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(4);
        var tasks=new ArrayList<java.util.concurrent.Future<?>>();
        try{
            for(String uid:List.of("a","c","d","e"))tasks.add(executor.submit(()->{
                var r=new MockHttpServletResponse(){
                    @Override public jakarta.servlet.ServletOutputStream getOutputStream(){
                        entered.countDown();
                        try{if(!finish.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("timeout");}
                        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
                        return super.getOutputStream();
                    }
                };
                service.baixar(uid,"stable",42,"arm64",null,r);assertArrayEquals(apk,r.getContentAsByteArray());return null;
            }));
            assertTrue(entered.await(10,java.util.concurrent.TimeUnit.SECONDS));
            status(429,()->service.baixar("a","stable",42,"arm64",null,new MockHttpServletResponse()));
            status(429,()->service.baixar("f","stable",42,"arm64",null,new MockHttpServletResponse()));
            var process=new ProcessBuilder("python3","-c","import fcntl,sys; f=open(sys.argv[1],'r+'); fcntl.lockf(f,fcntl.LOCK_EX|fcntl.LOCK_NB)",root.resolve("read.lock").toString()).redirectErrorStream(true).start();
            assertTrue(process.waitFor(5,java.util.concurrent.TimeUnit.SECONDS));assertNotEquals(0,process.exitValue());
            Files.writeString(root.resolve("grants.txt"),"stable c\nstable d\nstable e\nstable f\n");
            status(403,()->service.baixar("a","stable",42,"arm64","bytes=1-",new MockHttpServletResponse()));
        }finally{finish.countDown();executor.shutdown();}
        for(var task:tasks)task.get(10,java.util.concurrent.TimeUnit.SECONDS);
        var process=new ProcessBuilder("python3","-c","import fcntl,sys; f=open(sys.argv[1],'r+'); fcntl.lockf(f,fcntl.LOCK_EX|fcntl.LOCK_NB)",root.resolve("read.lock").toString()).start();
        assertTrue(process.waitFor(5,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());
        var r=new MockHttpServletResponse();service.baixar("f","stable",42,"arm64","bytes=2-",r);assertArrayEquals(new byte[]{3,4,5},r.getContentAsByteArray());
    }
    @Test void arquivoAusenteOuLinkNaoDisponibilizaRelease()throws Exception{
        Path file=root.resolve("stable/42/bevans-arm64.apk");Files.delete(file);
        status(503,()->service.versao("a","stable"));
        Files.createSymbolicLink(file,root.resolve("experimental/42/bevans-arm64.apk"));
        status(503,()->service.versao("a","stable"));
    }
}
