package se.kommunfix.cases;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the background jobs ({@link CaseJobs}) only when {@code kommunfix.jobs.enabled=true}
 * (application.properties: on unless {@code KOMMUNFIX_JOBS_ENABLED=false}). Tests switch them off
 * and call {@link CaseDeliveryService} and {@link DraftCleanupService} directly, so no job races a
 * test on the shared test database.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("kommunfix.jobs.enabled")
class CaseJobsConfiguration {

    @Bean
    CaseJobs caseJobs(CaseDeliveryService delivery, DraftCleanupService cleanup) {
        return new CaseJobs(delivery, cleanup);
    }
}
