package com.bevans.repository;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
@DataJpaTest(properties={"spring.config.import=",
 "spring.datasource.url=jdbc:postgresql://127.0.0.1:55435/bevans_validation?currentSchema=enrollment_service",
 "spring.datasource.username=postgres","spring.datasource.password=local-test-only",
 "spring.datasource.driver-class-name=org.postgresql.Driver","spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
 "spring.jpa.hibernate.ddl-auto=update","spring.sql.init.mode=never",
 "APP_INSCRICAO_IDEMPOTENCY_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
class InscricaoExcursaoPostgresIT extends InscricaoExcursaoIntegrationTest {}
