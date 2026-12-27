package io.libraryhub.transactionguard;

import java.util.List;

/**
 * A remote call made while a database connection was held.
 *
 * @param call        what was called, such as "HTTP POST https://bureau.example.com". Never holds a path or query,
 *                    which may contain personal data
 * @param transaction name of the transaction, usually class and method
 * @param situation   why the connection was held
 * @param calledFrom  nearest application code first
 */
public record Violation(String call, String transaction, String situation, List<String> calledFrom, String advice) {

    @Override
    public String toString() {
        return "Remote call while a database transaction is open: " + call
                + "\n  transaction: " + transaction + " (" + situation + ")"
                + "\n  called from: " + (calledFrom.isEmpty() ? "unknown" : String.join("\n               ", calledFrom))
                + "\n  what to do:  " + advice;
    }
}
