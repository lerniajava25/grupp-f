package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/**
 * The two background jobs exist only when {@code kommunfix.jobs.enabled=true}, run at the
 * configured intervals, and never let an exception's message (which could quote content) reach the
 * log. The services are mocks.
 */
@ExtendWith(OutputCaptureExtension.class)
class CaseJobsConfigurationTest {

    private final CaseDeliveryService delivery = mock(CaseDeliveryService.class);
    private final DraftCleanupService cleanup = mock(DraftCleanupService.class);

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(CaseJobsConfiguration.class)
                    .withBean(CaseDeliveryService.class, () -> delivery)
                    .withBean(DraftCleanupService.class, () -> cleanup)
                    .withPropertyValues(
                            "kommunfix.delivery.poll-interval=30s",
                            "kommunfix.cleanup.interval=1h");

    @Test
    void whenEnabledBothJobsAreScheduledAtTheirIntervals() {
        runner.withPropertyValues("kommunfix.jobs.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(CaseJobs.class);
                    assertThat(
                                    context
                                            .getBean(ScheduledTaskHolder.class)
                                            .getScheduledTasks()
                                            .stream()
                                            .map(ScheduledTask::getTask)
                                            .map(task -> (FixedDelayTask) task)
                                            .map(FixedDelayTask::getIntervalDuration))
                            .containsExactlyInAnyOrder(Duration.ofSeconds(30), Duration.ofHours(1));
                });
    }

    @Test
    void whenSwitchedOffThereAreNoJobs() {
        runner.withPropertyValues("kommunfix.jobs.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(CaseJobs.class));
    }

    @Test
    void withoutTheSettingThereAreNoJobs() {
        runner.run(context -> assertThat(context).doesNotHaveBean(CaseJobs.class));
    }

    @Test
    void theJobsCallTheServices() {
        CaseJobs jobs = new CaseJobs(delivery, cleanup);

        jobs.deliverDueCases();
        jobs.deleteExpiredDrafts();

        verify(delivery).deliverDueCases();
        verify(cleanup).deleteExpiredDrafts();
    }

    @Test
    void aFailingRunIsLoggedWithoutItsMessageAndTheJobKeepsGoing(CapturedOutput output) {
        when(delivery.deliverDueCases())
                .thenThrow(new IllegalStateException("Failing row contains (Storgatan 1)"));
        when(cleanup.deleteExpiredDrafts()).thenThrow(new IllegalArgumentException("Storgatan 1"));
        CaseJobs jobs = new CaseJobs(delivery, cleanup);

        jobs.deliverDueCases();
        jobs.deleteExpiredDrafts();

        assertThat(output)
                .contains("IllegalStateException")
                .contains("IllegalArgumentException")
                .doesNotContain("Storgatan");
    }
}
