package com.vigil.checking;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MonitorSchedulerTests {
    @Test
    void enabledConfigurationDispatchesAndKeepsTickingAfterFailure() throws InterruptedException {
        HealthCheckService service = mock(HealthCheckService.class);
        var continued = new CountDownLatch(1);
        when(service.countDueUpTo(anyInt())).thenReturn(1);
        when(service.checkNextDue()).thenThrow(new IllegalStateException()).thenAnswer(call -> {
            continued.countDown();
            return Optional.empty();
        });

        context(service).run(app -> {
            assertThat(app).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);
            assertThat(continued.await(5, TimeUnit.SECONDS)).isTrue();
        });
    }

    @Test
    void disabledConfigurationDoesNotRegisterScheduling() {
        HealthCheckService service = mock(HealthCheckService.class);
        context(service).withPropertyValues("vigil.scheduling.enabled=false").run(app -> {
            assertThat(app).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
            verifyNoInteractions(service);
        });
    }

    private static ApplicationContextRunner context(HealthCheckService service) {
        return new ApplicationContextRunner().withBean(HealthCheckService.class, () -> service)
                .withUserConfiguration(ProbeSchedulingConfiguration.class, MonitorScheduler.class, MonitorWorkerPool.class);
    }
}
