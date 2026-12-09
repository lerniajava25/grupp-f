package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

/**
 * The simulated sender is the CaseSender. It has no recipient setting: each case goes to its
 * municipality's address from the registry.
 */
class NotificationConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                    .withUserConfiguration(NotificationConfiguration.class);

    @Test
    void theSimulatedSenderIsTheCaseSender() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(CaseSender.class);
            assertThat(context.getBean(CaseSender.class)).isInstanceOf(SimulatedCaseSender.class);
            assertThat(context.getBean(SimulatedSenderProperties.class))
                    .isEqualTo(new SimulatedSenderProperties(false));
        });
    }

    @Test
    void failDeliveriesCanBeSwitchedOn() {
        runner.withPropertyValues("kommunfix.notification.simulated.fail-deliveries=true")
                .run(context ->
                        assertThat(
                                        context.getBean(SimulatedSenderProperties.class)
                                                .failDeliveries())
                                .isTrue());
    }
}
