package root.showcase.metadata.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataWorkerPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withPropertyValues("spring.profiles.active=test")
            .withUserConfiguration(EnablePropsConfig.class);

    @Test
    void metadataWorkerProperties_shouldBindValuesFromTestProfileYml() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(ctx -> {
                    MetadataWorkerProperties props = ctx.getBean(MetadataWorkerProperties.class);
                    assertThat(props.batchSize()).isEqualTo(10);
                    assertThat(props.fixedDelayMs()).isEqualTo(200L);
                    assertThat(props.maxRetries()).isEqualTo(1);
                    assertThat(props.maxQueueSize()).isEqualTo(10000);
                    assertThat(props.pool().coreSize()).isEqualTo(4);
                    assertThat(props.pool().maxSize()).isEqualTo(16);
                    assertThat(props.pool().queueCapacity()).isEqualTo(1000);
                    assertThat(props.pool().threadNamePrefix()).isEqualTo("meta-async-");
                });
    }

    @Test
    void overridesValuesFromExternalProperties() {
        runner.withPropertyValues(
                        "app.metadata.worker.batch-size=25",
                        "app.metadata.worker.fixed-delay-ms=500",
                        "app.metadata.worker.max-retries=5",
                        "app.metadata.worker.max-queue-size=99999",
                        "app.metadata.worker.pool.core-size=8",
                        "app.metadata.worker.pool.max-size=32",
                        "app.metadata.worker.pool.queue-capacity=2000",
                        "app.metadata.worker.pool.thread-name-prefix=custom-")
                .run(ctx -> {
                    MetadataWorkerProperties props = ctx.getBean(MetadataWorkerProperties.class);
                    assertThat(props.batchSize()).isEqualTo(25);
                    assertThat(props.fixedDelayMs()).isEqualTo(500L);
                    assertThat(props.maxRetries()).isEqualTo(5);
                    assertThat(props.maxQueueSize()).isEqualTo(99999);
                    assertThat(props.pool().coreSize()).isEqualTo(8);
                    assertThat(props.pool().maxSize()).isEqualTo(32);
                    assertThat(props.pool().queueCapacity()).isEqualTo(2000);
                    assertThat(props.pool().threadNamePrefix()).isEqualTo("custom-");
                });
    }

    @Configuration
    @EnableConfigurationProperties(MetadataWorkerProperties.class)
    static class EnablePropsConfig {
    }
}
