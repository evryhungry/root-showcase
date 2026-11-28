package root.showcase.metadata.worker;

import root.showcase.metadata.config.MetadataWorkerProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetadataQueueWorkerTest {

    private static final String QUEUE_KEY = "metadata:queue";

    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private ListOperations<String, String> listOperations;
    @Mock
    private MetadataAsyncProcessor asyncProcessor;

    private MetadataQueueWorker worker;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lenient().when(redisTemplate.opsForList()).thenReturn(listOperations);
    }

    private MetadataQueueWorker buildWorker(int batchSize) {
        return new MetadataQueueWorker(redisTemplate, asyncProcessor, props(batchSize));
    }

    private MetadataWorkerProperties props(int batchSize) {
        return new MetadataWorkerProperties(
                batchSize, 1000L, 2, 10000,
                new MetadataWorkerProperties.Pool(4, 16, 1000, "meta-async-"));
    }

    @Test
    void processQueueBatchAsync_nullResult_doesNotInvokeProcessor() {
        worker = buildWorker(10);
        when(listOperations.rightPop(QUEUE_KEY, 10L)).thenReturn(null);

        worker.processQueueBatchAsync();

        verify(asyncProcessor, never()).processJobAsync(anyString());
    }

    @Test
    void processQueueBatchAsync_emptyResult_doesNotInvokeProcessor() {
        worker = buildWorker(10);
        when(listOperations.rightPop(QUEUE_KEY, 10L)).thenReturn(Collections.emptyList());

        worker.processQueueBatchAsync();

        verify(asyncProcessor, never()).processJobAsync(anyString());
    }

    @Test
    void processQueueBatchAsync_popsBatchAndDispatchesPerJob_inSingleRoundTrip() {
        worker = buildWorker(3);
        List<String> jobs = List.of(
                "{\"requestId\":\"a\",\"url\":\"https://x.test/1\"}",
                "{\"requestId\":\"b\",\"url\":\"https://x.test/2\"}",
                "{\"requestId\":\"c\",\"url\":\"https://x.test/3\"}");
        when(listOperations.rightPop(QUEUE_KEY, 3L)).thenReturn(jobs);

        worker.processQueueBatchAsync();

        verify(listOperations, times(1)).rightPop(QUEUE_KEY, 3L);
        verify(asyncProcessor).processJobAsync("{\"requestId\":\"a\",\"url\":\"https://x.test/1\"}");
        verify(asyncProcessor).processJobAsync("{\"requestId\":\"b\",\"url\":\"https://x.test/2\"}");
        verify(asyncProcessor).processJobAsync("{\"requestId\":\"c\",\"url\":\"https://x.test/3\"}");
        verify(asyncProcessor, times(3)).processJobAsync(anyString());
    }

    @Test
    void processQueueBatchAsync_passesBatchSizeFromProperties_25() {
        worker = buildWorker(25);
        when(listOperations.rightPop(eq(QUEUE_KEY), anyLong()))
                .thenReturn(List.of("{\"requestId\":\"x\"}"));

        worker.processQueueBatchAsync();

        verify(listOperations).rightPop(QUEUE_KEY, 25L);
    }

    @Test
    void processQueueBatchAsync_passesBatchSizeFromProperties_1() {
        worker = buildWorker(1);
        when(listOperations.rightPop(eq(QUEUE_KEY), anyLong()))
                .thenReturn(List.of("{}"));

        worker.processQueueBatchAsync();

        verify(listOperations).rightPop(QUEUE_KEY, 1L);
        verify(asyncProcessor, times(1)).processJobAsync(anyString());
    }

    @Test
    void processQueueBatchAsync_partialBatch_dispatchesOnlyReturnedJobs() {
        worker = buildWorker(10);
        when(listOperations.rightPop(QUEUE_KEY, 10L))
                .thenReturn(List.of("{\"requestId\":\"a\"}", "{\"requestId\":\"b\"}"));

        worker.processQueueBatchAsync();

        verify(asyncProcessor, times(2)).processJobAsync(anyString());
    }
}
