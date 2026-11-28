package root.showcase.metadata.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataExecutorConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withPropertyValues("spring.profiles.active=test")
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(MetadataExecutorConfig.class);

    @Test
    void registersMetadataTaskExecutorBeanWithYmlDefaults() {
        runner.run(ctx -> {
            assertThat(ctx).hasBean("metadataTaskExecutor");
            ThreadPoolTaskExecutor executor =
                    ctx.getBean("metadataTaskExecutor", ThreadPoolTaskExecutor.class);
            assertThat(executor.getCorePoolSize()).isEqualTo(4);
            assertThat(executor.getMaxPoolSize()).isEqualTo(16);
            assertThat(executor.getQueueCapacity()).isEqualTo(1000);
            assertThat(executor.getThreadNamePrefix()).isEqualTo("meta-async-");
        });
    }

    @Test
    void reflectsPoolMaxSizeOverrideWithoutCodeChange() {
        runner.withPropertyValues("app.metadata.worker.pool.max-size=32")
                .run(ctx -> {
                    ThreadPoolTaskExecutor executor =
                            ctx.getBean("metadataTaskExecutor", ThreadPoolTaskExecutor.class);
                    assertThat(executor.getMaxPoolSize()).isEqualTo(32);
                });
    }

    @Test
    void appliesGracefulShutdownSettings() {
        runner.run(ctx -> {
            ThreadPoolTaskExecutor executor =
                    ctx.getBean("metadataTaskExecutor", ThreadPoolTaskExecutor.class);
            assertThat(executor)
                    .extracting("waitForTasksToCompleteOnShutdown", "awaitTerminationMillis")
                    .containsExactly(true, 30_000L);
        });
    }

    @Test
    void usesCallerRunsPolicyForRejectedTasks_preventsJobLossWhenPoolSaturated() {
        runner.run(ctx -> {
            ThreadPoolTaskExecutor executor =
                    ctx.getBean("metadataTaskExecutor", ThreadPoolTaskExecutor.class);
            assertThat(executor.getThreadPoolExecutor().getRejectedExecutionHandler())
                    .isInstanceOf(ThreadPoolExecutor.CallerRunsPolicy.class);
        });
    }

    @Test
    void rejectsInvalidPoolMaxSizeZero_failsContextStartup() {
        runner.withPropertyValues("app.metadata.worker.pool.max-size=0")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("max-size");
                });
    }

    @Test
    void rejectsBatchSizeZero_failsContextStartup() {
        runner.withPropertyValues("app.metadata.worker.batch-size=0")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("batch-size");
                });
    }

    @Test
    void rejectsMaxSizeLessThanCoreSize_failsContextStartup() {
        runner.withPropertyValues(
                        "app.metadata.worker.pool.core-size=10",
                        "app.metadata.worker.pool.max-size=4")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("core-size 이상");
                });
    }

    @Test
    void rejectsBlankThreadNamePrefix_failsContextStartup() {
        runner.withPropertyValues("app.metadata.worker.pool.thread-name-prefix=")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("thread-name-prefix");
                });
    }
}
