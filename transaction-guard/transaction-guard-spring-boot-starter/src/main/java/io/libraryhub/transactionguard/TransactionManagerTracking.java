package io.libraryhub.transactionguard;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.transaction.ConfigurableTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

/** Follows every blocking transaction manager. Reactive ones do not tie a transaction to a thread. */
final class TransactionManagerTracking implements BeanPostProcessor {

    private final OpenTransaction.Tracker tracker = new OpenTransaction.Tracker();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof PlatformTransactionManager && bean instanceof ConfigurableTransactionManager manager
                && !manager.getTransactionExecutionListeners().contains(tracker)) {
            manager.addListener(tracker);
        }
        return bean;
    }
}
