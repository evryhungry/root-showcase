package root.showcase.metadata.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.metadata.worker")
public record MetadataWorkerProperties(
        int batchSize,
        long fixedDelayMs,
        int maxRetries,
        int maxQueueSize,
        Pool pool
) {

    public record Pool(
            int coreSize,
            int maxSize,
            int queueCapacity,
            String threadNamePrefix
    ) {
    }
}
