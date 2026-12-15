package com.bevans.security;
import com.bevans.model.Usuario;
import com.bevans.repository.UsuarioRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.*;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.config.import=","app.firebase.enabled=false","spring.datasource.url=jdbc:h2:mem:distribuicao-http;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver",
 "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect","spring.jpa.hibernate.ddl-auto=create-drop","spring.sql.init.mode=never","app.updates.distribution.enabled=true"})
@AutoConfigureMockMvc
class DistribuicaoAtualizacaoHttpTest {
 static final Path root;
 static {try{root=Files.createTempDirectory("bevans-updates-test");Files.writeString(root.resolve("grants.txt"),"");Files.createFile(root.resolve("read.lock"));}catch(Exception e){throw new ExceptionInInitializerError(e);}}
 @DynamicPropertySource static void props(DynamicPropertyRegistry r){r.add("app.updates.distribution.root",root::toString);}
 @Autowired MockMvc mvc;@Autowired UsuarioRepository usuarios;
 @Test void autenticacaoGrantCanalRevogacaoEmCadaRange()throws Exception{
  String prefix="/atualizacoes/distribuicao",uid=UUID.randomUUID().toString();
  var u=new Usuario();u.setNome("Sintetico");u.setEmail(uid+"@test.invalid");u.setTelefone(uid);u.setFirebaseUid(uid);u.setTipo("PASSAGEIRO");usuarios.saveAndFlush(u);
  for(String path:new String[]{"/canais","/stable/versao","/stable/1/manifesto","/stable/1/assinatura","/stable/1/arm64/autorizacao","/stable/1/arm64/apk"})
   mvc.perform(get(prefix+path).header("Range","bytes=0-15")).andExpect(status().isUnauthorized());
  FirebaseAuth auth=mock(FirebaseAuth.class);FirebaseToken decoded=mock(FirebaseToken.class);when(decoded.getUid()).thenReturn(uid);when(auth.verifyIdToken("fixture",true)).thenReturn(decoded);
  try(var scope=mockStatic(FirebaseAuth.class)){
   scope.when(FirebaseAuth::getInstance).thenReturn(auth);
   mvc.perform(get(prefix+"/canais").header("Authorization","Bearer fixture")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
   mvc.perform(get(prefix+"/stable/1/arm64/apk").header("Authorization","Bearer fixture").header("Range","bytes=0-15")).andExpect(status().isForbidden());
   Files.writeString(root.resolve("grants.txt"),"stable "+uid+"\n");
   mvc.perform(get(prefix+"/canais").header("Authorization","Bearer fixture")).andExpect(status().isOk()).andExpect(jsonPath("$[0]").value("stable"));
   mvc.perform(get(prefix+"/experimental/1/arm64/apk").header("Authorization","Bearer fixture")).andExpect(status().isForbidden());
   mvc.perform(get(prefix+"/stable/1/arm64/apk").header("Authorization","Bearer fixture")).andExpect(status().isNotFound());
   Files.writeString(root.resolve("grants.txt"),"");
   mvc.perform(get(prefix+"/stable/1/arm64/apk").header("Authorization","Bearer fixture").header("Range","bytes=16-")).andExpect(status().isForbidden());
  }
 }
}
