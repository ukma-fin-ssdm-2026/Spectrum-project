/* (C)2026 */
package edu.ukma.ssdm.teamspectrum.logic.booking;

import edu.ukma.ssdm.teamspectrum.config.AppConfig.DbConfig;
import edu.ukma.ssdm.teamspectrum.logic.common.PositiveDuration;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jooq.DSLContext;
import org.jooq.Isolation;
import org.jooq.impl.DSL;

/** Runs one transaction attempt with timeouts capped by the operation deadline. */
@ApplicationScoped
public class InventoryTransactionExecutor {
  private final DSLContext dsl;
  private final DbConfig dbConfig;

  @Inject
  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      justification = "CDI injects shared infrastructure and immutable application configuration")
  public InventoryTransactionExecutor(DSLContext dsl, DbConfig dbConfig) {
    this.dsl = dsl;
    this.dbConfig = dbConfig;
  }

  public <T> T execute(InventoryTransactionInvocation<T> invocation, PositiveDuration lockTimeout) {
    invocation.remainingMillis();
    return dsl.transactionResult(
        configuration -> {
          DSLContext tx = DSL.using(configuration);
          tx.setLocal(
                  "transaction_timeout",
                  DSL.inline(
                      Math.min(
                          dbConfig.transactionTimeout().value().toMillis(),
                          invocation.remainingMillis())))
              .execute();
          tx.setLocal(
                  "lock_timeout",
                  DSL.inline(
                      Math.min(lockTimeout.value().toMillis(), invocation.remainingMillis())))
              .execute();
          tx.setLocal(
                  "statement_timeout",
                  DSL.inline(
                      Math.min(
                          dbConfig.queryTimeout().value().toMillis(),
                          invocation.remainingMillis())))
              .execute();
          invocation.remainingMillis();
          return invocation.operation().apply(tx);
        },
        Isolation.REPEATABLE_READ);
  }
}
