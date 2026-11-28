package root.showcase.metadata.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.dto.MetadataResponseDto;
import root.showcase.metadata.config.MetadataWorkerProperties;
import root.showcase.metadata.event.JobTiming;
import root.showcase.metadata.event.MetadataEventLogger;
import root.showcase.metadata.exception.PermanentMetadataException;
import root.showcase.metadata.exception.TransientMetadataException;
import root.showcase.metadata.security.UrlSafetyValidator;
import root.showcase.metadata.service.MetadataProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetadataAsyncProcessorTest {

    private static final Instant STARTED_AT = Instant.parse("2026-10-06T09:00:03Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(STARTED_AT, ZoneOffset.UTC);

    @Mock
    private MetadataProcessor processor;
    @Mock
    private RedisTemplate<String, String> redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private MetadataEventLogger eventLogger;
    @Mock
    private UrlSafetyValidator urlSafetyValidator;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MetadataAsyncProcessor asyncProcessor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        asyncProcessor = buildProcessor(props(2));
    }

    private MetadataAsyncProcessor buildProcessor(MetadataWorkerProperties properties) {
        return new MetadataAsyncProcessor(
                processor, objectMapper, redisTemplate, eventLogger, urlSafetyValidator, properties, FIXED_CLOCK);
    }

    private MetadataWorkerProperties props(int maxRetries) {
        return new MetadataWorkerProperties(
                10, 1000L, maxRetries, 10000,
                new MetadataWorkerProperties.Pool(4, 16, 1000, "meta-async-"));
    }

    private String job(String url) {
        return "{\"requestId\":\"req-1\",\"url\":\"" + url + "\"}";
    }

    @Test
    void processJobAsync_success_writesResultKeyAndLogsSuccess() {
        MetadataResponseDto dto = new MetadataResponseDto();
        dto.setLinkedUrl("https://www.linkedin.com/in/x");
        dto.setTitle("Example");
        when(processor.fetchMetadata(anyString())).thenReturn(dto);

        asyncProcessor.processJobAsync(job("https://www.linkedin.com/in/x")).join();

        verify(valueOperations).set(eq("metadata_result:req-1"), anyString(), eq(Duration.ofHours(1)));
        verify(eventLogger).recordFinalResult(eq("req-1"), eq("linkedin.com"),
                eq(MetadataEventLogger.Result.success), any(JobTiming.class), isNull());
    }

    @Test
    void processJobAsync_invalidUrl_writesFailedKeyAndLogsFailed() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new IllegalArgumentException("invalid http/https URL"));

        asyncProcessor.processJobAsync(job("ftp://bad")).join();

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("metadata_result:req-1"), body.capture(), eq(Duration.ofHours(1)));
        assertTrue(body.getValue().contains("\"status\":\"failed\""));
        assertTrue(body.getValue().contains("\"reason\":\"invalid_url\""));
        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("invalid_url"));
    }

    @Test
    void processJobAsync_unknownHost_classifiedAsDnsFail() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new RuntimeException(new UnknownHostException("no-such-host-xyz.test")));

        asyncProcessor.processJobAsync(job("https://no-such-host-xyz.test")).join();

        verify(eventLogger).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("dns_fail"));
    }

    @Test
    void processJobAsync_timeout_classifiedAsTimeout() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new RuntimeException(new TimeoutException("read timeout")));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(eventLogger).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("timeout"));
    }

    @Test
    void processJobAsync_http4xx_classifiedAsHttp4xx() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new IllegalStateException("metadata http 404"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(eventLogger).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("http_4xx"));
    }

    @Test
    void processJobAsync_http5xx_classifiedAsHttp5xx() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new IllegalStateException("metadata http 503"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(eventLogger).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("http_5xx"));
    }

    @Test
    void processJobAsync_emptyHtml_classifiedAsEmptyHtml() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new IllegalStateException("empty html"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(eventLogger).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("empty_html"));
    }

    @Test
    void processJobAsync_validatorBlocks_skipsFetchAndLogsBlockedHostReason() {
        doThrow(new PermanentMetadataException("blocked_host", "blocked host: 127.0.0.1"))
                .when(urlSafetyValidator).check(anyString());

        asyncProcessor.processJobAsync(job("http://127.0.0.1/admin")).join();

        verify(processor, never()).fetchMetadata(anyString());
        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("blocked_host"));
    }

    @Test
    void processJobAsync_processorThrowsTransient_classifiedByReason() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "request timed out"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("timeout"));
    }

    // ---- retry + 풀 분리 동작 ----

    @Test
    void retry_transientThenSuccess_logsOneRetryThenSuccess() {
        MetadataResponseDto dto = new MetadataResponseDto();
        dto.setLinkedUrl("https://linkedin.com/in/x");
        dto.setTitle("OK");
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "first attempt timed out"))
                .thenReturn(dto);

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(processor, times(2)).fetchMetadata(anyString());
        verify(eventLogger, times(1)).recordResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), eq("timeout"));
        verify(eventLogger, times(1)).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.success), any(JobTiming.class), isNull());
        verify(eventLogger, never()).recordFinalResult(any(), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), anyString());
    }

    @Test
    void retry_transientExhausted_writesFailedKeyAndLogsFailedReason() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("http_5xx", "metadata http 502"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        // max-retries=2 → 총 3 attempt
        verify(processor, times(3)).fetchMetadata(anyString());
        // 처음 2회는 retry 이벤트
        verify(eventLogger, times(2)).recordResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), eq("http_5xx"));
        // 마지막 1회는 failed 이벤트
        verify(eventLogger, times(1)).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("http_5xx"));
        verify(valueOperations).set(eq("metadata_result:req-1"), anyString(), eq(Duration.ofHours(1)));
    }

    @Test
    void permanent_immediateFailure_noRetry() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("http_4xx", "metadata http 404"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(processor, times(1)).fetchMetadata(anyString());
        verify(eventLogger, never()).recordResult(any(), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), anyString());
        verify(eventLogger, times(1)).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("http_4xx"));
    }

    @Test
    void maxRetriesBinding_zero_failsOnFirstTransientWithoutRetry() {
        asyncProcessor = buildProcessor(props(0));
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "timed out"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(processor, times(1)).fetchMetadata(anyString()); // 0 retries → 1 attempt
        verify(eventLogger, never()).recordResult(any(), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), anyString());
        verify(eventLogger, times(1)).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("timeout"));
    }

    @Test
    void maxRetriesBinding_five_retriesUpToFiveTimesBeforeFailure() {
        asyncProcessor = buildProcessor(props(5));
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "timed out"));

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(processor, times(6)).fetchMetadata(anyString()); // 5 retries → 6 attempts
        verify(eventLogger, times(5)).recordResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), eq("timeout"));
        verify(eventLogger, times(1)).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("timeout"));
    }

    // ---- 004: 구간 지연(큐 대기·처리·전체) 기록 ----

    private String jobEnqueuedAt(String url, String enqueuedAt) {
        return "{\"requestId\":\"req-1\",\"url\":\"" + url + "\",\"enqueuedAt\":\"" + enqueuedAt + "\"}";
    }

    private String enqueuedSecondsBeforeStart(long seconds) {
        return String.valueOf(STARTED_AT.minusSeconds(seconds).toEpochMilli());
    }

    private MetadataResponseDto okDto() {
        MetadataResponseDto dto = new MetadataResponseDto();
        dto.setLinkedUrl("https://linkedin.com/in/x");
        dto.setTitle("OK");
        return dto;
    }

    private JobTiming captureFinalTiming(MetadataEventLogger.Result result) {
        ArgumentCaptor<JobTiming> timing = ArgumentCaptor.forClass(JobTiming.class);
        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(), eq(result), timing.capture(), any());
        return timing.getValue();
    }

    @Test
    void timing_success_recordsQueueWaitFromEnqueuedAtAndOneAttempt() {
        when(processor.fetchMetadata(anyString())).thenReturn(okDto());

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", enqueuedSecondsBeforeStart(3))).join();

        JobTiming timing = captureFinalTiming(MetadataEventLogger.Result.success);
        assertThat(timing.queueWaitMs()).isEqualTo(3000L);
        assertThat(timing.totalMs()).isEqualTo(3000L + timing.processingMs());
        assertThat(timing.attempts()).isEqualTo(1);
    }

    @Test
    void timing_transientThenSuccess_countsTwoAttemptsAndKeepsRetryEventFormat() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "first attempt timed out"))
                .thenReturn(okDto());

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", enqueuedSecondsBeforeStart(1))).join();

        verify(eventLogger, times(1)).recordResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.retry), any(Duration.class), eq("timeout"));
        assertThat(captureFinalTiming(MetadataEventLogger.Result.success).attempts()).isEqualTo(2);
    }

    @Test
    void timing_transientExhausted_failedIncludesTimingWithAllAttempts() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("http_5xx", "metadata http 502"));

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", enqueuedSecondsBeforeStart(2))).join();

        JobTiming timing = captureFinalTiming(MetadataEventLogger.Result.failed);
        assertThat(timing.attempts()).isEqualTo(3); // max-retries=2
        assertThat(timing.queueWaitMs()).isEqualTo(2000L);
    }

    @Test
    void timing_permanentFailure_countsOneAttempt() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("http_4xx", "metadata http 404"));

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", enqueuedSecondsBeforeStart(1))).join();

        assertThat(captureFinalTiming(MetadataEventLogger.Result.failed).attempts()).isEqualTo(1);
    }

    @Test
    void timing_blockedBeforeFetch_countsZeroAttempts() {
        doThrow(new PermanentMetadataException("blocked_host", "blocked host: 127.0.0.1"))
                .when(urlSafetyValidator).check(anyString());

        asyncProcessor.processJobAsync(jobEnqueuedAt("http://127.0.0.1/admin", enqueuedSecondsBeforeStart(1))).join();

        JobTiming timing = captureFinalTiming(MetadataEventLogger.Result.failed);
        assertThat(timing.attempts()).isZero();
        assertThat(timing.queueWaitMs()).isEqualTo(1000L);
    }

    @Test
    void timing_legacyJobWithoutEnqueuedAt_processesNormallyWithoutQueueWait() {
        when(processor.fetchMetadata(anyString())).thenReturn(okDto());

        asyncProcessor.processJobAsync(job("https://linkedin.com/in/x")).join();

        verify(valueOperations).set(eq("metadata_result:req-1"), anyString(), eq(Duration.ofHours(1)));
        JobTiming timing = captureFinalTiming(MetadataEventLogger.Result.success);
        assertThat(timing.queueWaitMs()).isNull();
        assertThat(timing.totalMs()).isNull();
        assertThat(timing.attempts()).isEqualTo(1);
    }

    @Test
    void timing_nonNumericEnqueuedAt_treatedAsUnmeasured() {
        when(processor.fetchMetadata(anyString())).thenReturn(okDto());

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", "not-a-number")).join();

        verify(valueOperations).set(eq("metadata_result:req-1"), anyString(), eq(Duration.ofHours(1)));
        assertThat(captureFinalTiming(MetadataEventLogger.Result.success).queueWaitMs()).isNull();
    }

    @Test
    void finalResults_useRecordFinalResultNotLegacyRecordResult() {
        when(processor.fetchMetadata(anyString())).thenReturn(okDto());

        asyncProcessor.processJobAsync(jobEnqueuedAt("https://linkedin.com/in/x", enqueuedSecondsBeforeStart(1))).join();

        verify(eventLogger, never()).recordResult(any(), any(), eq(MetadataEventLogger.Result.success), any(), any());
        verify(eventLogger, never()).recordResult(any(), any(), eq(MetadataEventLogger.Result.failed), any(), any());
    }

    // ---- 005: 최종 실패 시 대체 데이터(done 형식) 저장 ----

    private com.fasterxml.jackson.databind.JsonNode savedResult() throws Exception {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("metadata_result:req-1"), body.capture(), eq(Duration.ofHours(1)));
        return objectMapper.readTree(body.getValue());
    }

    private void assertFallbackResult(String linkedUrl, String title) throws Exception {
        com.fasterxml.jackson.databind.JsonNode saved = savedResult();
        assertThat(saved.has("status")).isFalse();
        assertThat(saved.get("linkedUrl").asText()).isEqualTo(linkedUrl);
        assertThat(saved.get("title").asText()).isEqualTo(title);
        assertThat(saved.get("thumbnail").isNull()).isTrue();
        assertThat(saved.get("siteName").isNull()).isTrue();
    }

    @Test
    void handleFailure_shouldSaveFallbackWhenTransientExhausted() throws Exception {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("timeout", "request timed out"));

        asyncProcessor.processJobAsync(job("https://x.com/user/status/1")).join();

        assertFallbackResult("https://x.com/user/status/1", "x.com");
        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("timeout"));
    }

    @Test
    void handleFailure_shouldSaveFallbackForHttp4xx() throws Exception {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("http_4xx", "metadata http 404"));

        asyncProcessor.processJobAsync(job("https://naver.me/abc")).join();

        assertFallbackResult("https://naver.me/abc", "naver.me");
        verify(eventLogger).recordFinalResult(eq("req-1"), anyString(),
                eq(MetadataEventLogger.Result.failed), any(JobTiming.class), eq("http_4xx"));
    }

    @Test
    void handleFailure_shouldSaveFallbackForDnsFail() throws Exception {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("dns_fail", "dns lookup failed"));

        asyncProcessor.processJobAsync(job("https://www.no-such-host.test/a")).join();

        assertFallbackResult("https://www.no-such-host.test/a", "no-such-host.test");
    }

    @Test
    void handleFailure_shouldSaveFallbackForBlockedHostWithoutFetch() throws Exception {
        doThrow(new PermanentMetadataException("blocked_host", "blocked host: 127.0.0.1"))
                .when(urlSafetyValidator).check(anyString());

        asyncProcessor.processJobAsync(job("http://127.0.0.1/admin")).join();

        verify(processor, never()).fetchMetadata(anyString());
        assertFallbackResult("http://127.0.0.1/admin", "127.0.0.1");
    }

    @Test
    void handleFailure_shouldNormalizeShareTextForFallbackLinkedUrl() throws Exception {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new TransientMetadataException("io_error", "reset"));

        asyncProcessor.processJobAsync(job("[네이버 블로그] 제목 https://blog.naver.com/abc/123")).join();

        assertFallbackResult("https://blog.naver.com/abc/123", "blog.naver.com");
    }

    @Test
    void handleFailure_shouldKeepFailedResultForInvalidUrlReason() throws Exception {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("invalid_url", "no http/https url found"));

        asyncProcessor.processJobAsync(job("링크 없는 텍스트")).join();

        com.fasterxml.jackson.databind.JsonNode saved = savedResult();
        assertThat(saved.get("status").asText()).isEqualTo("failed");
        assertThat(saved.get("reason").asText()).isEqualTo("invalid_url");
    }

    @Test
    void handleFailure_shouldNotWriteResultWhenJobUnparseable() {
        asyncProcessor.processJobAsync("not-json").join();

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }


    @Test
    void handleFailure_shouldRecordMaskedInputForInvalidUrl() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("invalid_url", "no http/https url found"));

        asyncProcessor.processJobAsync(job("instagram://share?token=secret")).join();

        verify(eventLogger).recordInvalidInput("req-1", "instagram://share?***", 30);
    }

    @Test
    void handleFailure_shouldNotRecordInputForOtherReasons() {
        when(processor.fetchMetadata(anyString()))
                .thenThrow(new PermanentMetadataException("http_4xx", "metadata http 404"));

        asyncProcessor.processJobAsync(job("https://example.com/a?token=secret")).join();

        verify(eventLogger, never()).recordInvalidInput(any(), any(), org.mockito.ArgumentMatchers.anyInt());
    }
}
