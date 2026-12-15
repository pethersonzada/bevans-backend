package com.bevans.service;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Trava POSIX compartilhada com lockf do publicador (Linux).
 * Um único FileLock por serviço/JVM, com contagem de leitores, evita locks
 * sobrepostos da própria JVM. O inode é permanente e não pode ser substituído.
 */
final class LeituraDistribuicaoLock {
    private final Path root;
    private FileChannel channel;
    private FileLock lock;
    private int readers;

    LeituraDistribuicaoLock(Path root){this.root=root;}

    private static ResponseStatusException unavailable(){
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Distribuição temporariamente indisponível.");
    }

    synchronized Lease entrar(){
        if(readers>0){
            if(lock==null||!lock.isValid())throw unavailable();
            readers++;
            return new Lease(this);
        }
        FileChannel candidate=null;
        try{
            Path path=root.resolve("read.lock");
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||!root.toRealPath().equals(root)
                ||!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException();
            candidate=FileChannel.open(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
            FileLock acquired=candidate.tryLock(0,Long.MAX_VALUE,true);
            if(acquired==null||!acquired.isShared())throw new IOException();
            channel=candidate;lock=acquired;readers=1;
            return new Lease(this);
        }catch(IOException|OverlappingFileLockException|UnsupportedOperationException e){
            if(candidate!=null)try{candidate.close();}catch(IOException ignored){}
            throw unavailable();
        }
    }

    private synchronized void sair(){
        if(--readers==0){
            try{if(lock!=null)lock.release();}catch(IOException ignored){}
            finally{
                try{if(channel!=null)channel.close();}catch(IOException ignored){}
                channel=null;lock=null;
            }
        }
    }

    static final class Lease implements AutoCloseable{
        private LeituraDistribuicaoLock gate;
        Lease(LeituraDistribuicaoLock gate){this.gate=gate;}
        @Override public synchronized void close(){
            if(gate!=null){gate.sair();gate=null;}
        }
    }
}
