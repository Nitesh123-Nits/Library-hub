package io.libraryhub.audit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "audit-trail.keys.k1=dGVzdC1vbmx5LXNlY3JldC1udW1iZXItb25lLTMyLWJ5dGVz", "audit-trail.active-key=k1"})
class AuditedAnnotationTest {

    @Autowired
    LoanService loans;
    @Autowired
    AuditTrail trail;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM audit_chain");
        jdbc.update("DELETE FROM loan");
    }

    @Test
    void recordsCreationUpdateAndDeletion() {
        AuditScope.runAs(Actor.customer("C-1"), () -> {
            loans.create("L-1", 100);
            loans.changeLimit("L-1", 200, "salary revised");
            loans.delete("L-1");
        });
        List<AuditRecord> history = history();
        assertThat(history).hasSize(3);
        assertThat(history.get(2).changes()).isEqualTo("{\"id\":{\"from\":null,\"to\":\"L-1\"},\"limit\":{\"from\":null,\"to\":100}}");
        assertThat(history.get(1).changes()).isEqualTo("{\"limit\":{\"from\":100,\"to\":200}}");
        assertThat(history.get(1).reason()).isEqualTo("salary revised");
        assertThat(history.get(1).actor()).isEqualTo(Actor.customer("C-1"));
        assertThat(history.get(0).changes()).contains("\"to\":null");
    }

    @Test
    void aFailedChangeLeavesNoRecord() {
        AuditScope.runAs(Actor.customer("C-1"), () -> {
            loans.create("L-1", 100);
            assertThatThrownBy(() -> loans.changeLimit("L-1", -1, "typo")).isInstanceOf(IllegalArgumentException.class);
        });
        assertThat(history()).hasSize(1);
    }

    @Test
    void aChangeThatCannotBeAuditedIsRolledBack() {
        assertThatThrownBy(() -> loans.create("L-1", 100)).hasMessageContaining("No actor");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan", Integer.class)).isZero();
    }

    @Test
    void theScopeEndsAndNests() {
        AuditScope.runAs(Actor.customer("outer"), () -> {
            AuditScope.runAs(Actor.systemJob("inner"), () -> assertThat(AuditScope.current().id()).isEqualTo("inner"));
            assertThat(AuditScope.current().id()).isEqualTo("outer");
        });
        assertThat(AuditScope.current()).isNull();
    }

    @Test
    void refusesAMethodWithoutATransactionBeforeItRuns() {
        assertThatThrownBy(() -> loans.notTransactional("L-1")).hasMessageContaining("@Transactional");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan", Integer.class)).isZero();
    }

    @Test
    void refusesToStartWhenAMethodCannotBeAudited() {
        SpringApplication application = new SpringApplication(TestApp.class, Broken.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        assertThatThrownBy(() -> application.run("--audit-trail.keys.k1=" + AuditTrailFixture.SECRET_1, "--audit-trail.active-key=k1"))
                .hasStackTraceContaining("must not be private or final");
    }

    private List<AuditRecord> history() {
        return trail.history("LOAN", "L-1", Long.MAX_VALUE, 10);
    }

    record Loan(String id, int limit) {
    }

    @Service
    static class LoanService {
        private final JdbcTemplate jdbc;

        LoanService(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional
        @Audited(action = "LOAN_CREATED", entityType = "LOAN", entityId = "#result.id")
        public Loan create(String id, int limit) {
            jdbc.update("INSERT INTO loan (id, credit_limit) VALUES (?, ?)", id, limit);
            return new Loan(id, limit);
        }

        @Transactional
        @Audited(action = "LIMIT_CHANGED", entityType = "LOAN", entityId = "#id", reason = "#reason")
        public void changeLimit(String id, int limit, String reason) {
            jdbc.update("UPDATE loan SET credit_limit = ? WHERE id = ?", limit, id);
            if (limit < 0) {
                throw new IllegalArgumentException("negative limit");
            }
        }

        @Transactional
        @Audited(action = "LOAN_DELETED", entityType = "LOAN", entityId = "#id")
        public void delete(String id) {
            jdbc.update("DELETE FROM loan WHERE id = ?", id);
        }

        @Audited(action = "X", entityType = "LOAN", entityId = "#id")
        public void notTransactional(String id) {
            jdbc.update("INSERT INTO loan (id, credit_limit) VALUES (?, 1)", id);
        }
    }

    static class LoanSource implements AuditSource {
        private final JdbcTemplate jdbc;

        LoanSource(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public String entityType() {
            return "LOAN";
        }

        @Override
        public Object snapshot(String id) {
            return jdbc.query("SELECT id, credit_limit FROM loan WHERE id = ?",
                    (rs, n) -> new Loan(rs.getString(1), rs.getInt(2)), id).stream().findFirst().orElse(null);
        }
    }

    static class Broken {
        @Transactional
        @Audited(action = "X", entityType = "LOAN", entityId = "'1'")
        public final void change() {
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({LoanService.class, LoanSource.class})
    static class TestApp {

        @Bean
        DataSource dataSource() {
            DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:annotation;MODE=MySQL;DB_CLOSE_DELAY=-1");
            new JdbcTemplate(dataSource).execute("DROP ALL OBJECTS");
            new ResourceDatabasePopulator(new ClassPathResource("audit-trail/schema-mysql.sql")).execute(dataSource);
            new JdbcTemplate(dataSource).execute("CREATE TABLE loan (id VARCHAR(20) PRIMARY KEY, credit_limit INT)");
            return dataSource;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
    }
}
