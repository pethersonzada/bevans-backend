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
}
