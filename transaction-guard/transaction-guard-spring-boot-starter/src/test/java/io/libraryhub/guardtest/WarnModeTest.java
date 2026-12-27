package io.libraryhub.guardtest;

import io.libraryhub.guardtest.GuardTestApplication.Inner;
import io.libraryhub.guardtest.GuardTestApplication.Outer;
import io.libraryhub.transactionguard.TransactionGuard;
import io.libraryhub.transactionguard.ViolationListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class WarnModeTest {

    private static final AtomicInteger HEARD = new AtomicInteger();

    @Test
    void warnsOncePerPlaceAndLetsTheCallThrough(CapturedOutput output) {
        HEARD.set(0);
        run((outer, inner) -> {
            for (int i = 0; i < 5; i++) {
                outer.inTransaction(inner::callPartner);
            }
        }, "--transaction-guard.mode=warn");
        assertThat(warnings(output)).isEqualTo(1);
        assertThat(output.getAll()).contains("Outer.inTransaction", "Inner.callPartner", "ViolationListener failed").doesNotContain("ABCPE1234F");
        assertThat(HEARD.get()).as("listeners hear every one").isEqualTo(5);
    }

    @Test
    void canBeTurnedOffOrNarrowed(CapturedOutput output) {
        BiConsumer<Outer, Inner> violation = (outer, inner) -> outer.inTransaction(inner::callPartner);
        run(violation, "--transaction-guard.mode=off");
        run(violation, "--transaction-guard.mode=fail", "--transaction-guard.ignored-transactions=*Outer.inTransaction");
        run(violation, "--transaction-guard.mode=fail", "--transaction-guard.ignored-calls=HTTP * http://localhost*");
        run((outer, inner) -> outer.payAndPublish(), "--transaction-guard.mode=fail", "--transaction-guard.check-after-commit=false");
        assertThat(warnings(output)).isZero();
    }

    private static long warnings(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("Remote call while a database transaction is open")).count();
    }

    private static void run(BiConsumer<Outer, Inner> work, String... arguments) {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(GuardTestApplication.class, Listener.class)
                .web(WebApplicationType.NONE).run(arguments)) {
            work.accept(context.getBean(Outer.class), context.getBean(Inner.class));
            assertThat(context.getBean(TransactionGuard.class)).isNotNull();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Listener {
        @Bean
        ViolationListener failingListener() {
            return violation -> {
                HEARD.incrementAndGet();
                throw new IllegalStateException("broken listener");
            };
        }
    }
}
