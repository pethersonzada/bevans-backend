package com.bevans;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.bevans.config.FirebaseConfig;

@SpringBootTest(properties = {
        "spring.config.import=",
        "app.firebase.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:context-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never"
})
class VanappBackendApplicationTests {
    @MockitoBean FirebaseConfig firebaseConfig;
    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.context.ApplicationContext contexto;

    @Test
    void naoCriaUsuarioLocalPadrao() {
        org.junit.jupiter.api.Assertions.assertTrue(contexto.getBeansOfType(
                org.springframework.security.core.userdetails.UserDetailsService.class).isEmpty());
    }


	@Test
	void contextLoads() {
	}

}
