package com.bevans.service;
import java.io.ByteArrayOutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class IntegridadeApkTest {
 @TempDir Path root;
 @Test void verificaBlocosMesmoComSeloAnteriorERecusaCorrupcao()throws Exception{
  byte[] data=new byte[IntegridadeApk.BLOCO+30];new Random(42).nextBytes(data);
  Path p=root.resolve("apk");Files.write(p,data);
  String sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
  var cache=new IntegridadeApk();
  try(var file=FileChannel.open(p,StandardOpenOption.READ)){
   var selo=cache.validar(p,file,data.length,sha);
   assertSame(selo,cache.validar(p,file,data.length,sha));
   var out=new ByteArrayOutputStream();
   cache.transferir(file,selo,IntegridadeApk.BLOCO-3,IntegridadeApk.BLOCO+5,out);
   assertArrayEquals(Arrays.copyOfRange(data,IntegridadeApk.BLOCO-3,IntegridadeApk.BLOCO+6),out.toByteArray());
   data[IntegridadeApk.BLOCO+1]^=1;Files.write(p,data);
   var bad=new ByteArrayOutputStream();
   assertThrows(IntegridadeApk.Invalido.class,()->cache.transferir(file,selo,IntegridadeApk.BLOCO,IntegridadeApk.BLOCO+4,bad));
   assertEquals(0,bad.size());
  }
 }
 @Test void cacheLimitadoRetomadaEPerfilSintetico()throws Exception{
  var cache=new IntegridadeApk();
  byte[] block=new byte[IntegridadeApk.BLOCO];new Random(7).nextBytes(block);
  var digest=MessageDigest.getInstance("SHA-256");
  Path p=root.resolve("large");
  try(var out=Files.newOutputStream(p)){for(int n=0;n<512;n++){out.write(block);digest.update(block);}}
  long size=Files.size(p);String sha=HexFormat.of().formatHex(digest.digest());
  var cpu=java.lang.management.ManagementFactory.getThreadMXBean();
  long t=System.nanoTime(),c=cpu.isCurrentThreadCpuTimeSupported()?cpu.getCurrentThreadCpuTime():-1;
  IntegridadeApk.Selo first;
  try(var f=FileChannel.open(p,StandardOpenOption.READ)){
   first=cache.validar(p,f,size,sha);
   long cold=System.nanoTime()-t;
   assertEquals(512,first.blocos().length);
   t=System.nanoTime();
   for(int n=0;n<32;n++){assertSame(first,cache.validar(p,f,size,sha));cache.transferir(f,first,n*1024L,n*1024L+1023,java.io.OutputStream.nullOutputStream());}
   long warm=System.nanoTime()-t;
   var interrupted=new java.io.OutputStream(){@Override public void write(int n)throws java.io.IOException{throw new java.io.IOException("interrompido");}};
   assertThrows(java.io.IOException.class,()->cache.transferir(f,first,0,size-1,interrupted));
   cache.transferir(f,first,size-1024,size-1,java.io.OutputStream.nullOutputStream());
   long cpuUsed=c<0?-1:cpu.getCurrentThreadCpuTime()-c;
   System.out.printf("perfil_sintetico bytes=%d cold_ms=%.3f warm_32_range_ms=%.3f cpu_ms=%.3f heap_max_bytes=%d hashes_bytes=%d%n",size,cold/1e6,warm/1e6,cpuUsed/1e6,Runtime.getRuntime().maxMemory(),first.blocos().length*32);
   assertTrue(Runtime.getRuntime().maxMemory()>0);
  }
  for(int n=0;n<4;n++){Path q=root.resolve("small"+n);Files.write(q,block);try(var f=FileChannel.open(q,StandardOpenOption.READ)){cache.validar(q,f,block.length,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(block)));}}
  try(var f=FileChannel.open(p,StandardOpenOption.READ)){assertNotSame(first,cache.validar(p,f,size,sha));}
 }
}
