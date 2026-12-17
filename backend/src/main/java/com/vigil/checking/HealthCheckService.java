package com.vigil.checking;

import com.vigil.identity.security.CurrentUser;
import com.vigil.monitors.MonitorProbeClaims;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class HealthCheckService {
    private final MonitorProbeClaims claims;
    private final CheckCompletion completion;
    private final ProbeExecution execution;
    private final TransactionTemplate transactions;
    private final Semaphore available = new Semaphore(HttpProbe.MAX_PROBES);

    HealthCheckService(MonitorProbeClaims claims, CheckCompletion completion, ProbeExecution execution,
                       PlatformTransactionManager transactionManager) {
        this.claims = claims;
        this.completion = completion;
        this.execution = execution;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional(propagation = Propagation.NEVER)
    public Optional<UUID> checkDue(CurrentUser owner, UUID monitorId) throws InterruptedException {
        return run(() -> claims.claim(owner, monitorId));
    }

    @Transactional(propagation = Propagation.NEVER)
    public Optional<UUID> checkNextDue() throws InterruptedException {
        return run(claims::claimNext);
    }

    @Transactional(readOnly = true)
    public int countDueUpTo(int limit) {
        return claims.countDueUpTo(limit);
    }

    private Optional<UUID> run(Supplier<Optional<MonitorProbeClaims.Lease>> select) throws InterruptedException {
        if (!available.tryAcquire()) {
            return Optional.empty();
        }
        try {
            var claim = transactions.execute(status -> select.get());
            if (claim.isEmpty()) {
                return Optional.empty();
            }
            var lease = claim.orElseThrow();
            var observed = execution.execute(lease);
            if (observed.isEmpty()) {
                transactions.executeWithoutResult(status -> claims.release(lease));
                return Optional.empty();
            }
            return completion.accept(lease, observed.orElseThrow());
        } finally {
            available.release();
        }
    }
}
