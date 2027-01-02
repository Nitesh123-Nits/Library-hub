package io.libraryhub.observability;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;

/** Uses PII Shield's rules. Found by name, so that neither library needs the other. */
final class PiiShieldMasker {

    static final String PII_MASKER = "io.piishield.core.PiiMasker";

    private PiiShieldMasker() {
    }

    static TraceValueMasker from(BeanFactory beans) {
        Class<?> type = ClassUtils.resolveClassName(PII_MASKER, PiiShieldMasker.class.getClassLoader());
        Object masker = beans.getBeanProvider(type).getIfAvailable();
        if (masker == null) { // PII Shield is switched off
            return value -> value;
        }
        Method mask = ClassUtils.getMethod(type, "mask", String.class);
        return value -> (String) ReflectionUtils.invokeMethod(mask, masker, value);
    }
}
