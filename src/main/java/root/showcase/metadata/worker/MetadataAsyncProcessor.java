package root.showcase.metadata.worker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import root.showcase.metadata.config.MetadataWorkerProperties;
import root.showcase.metadata.dto.MetadataResponseDto;
import root.showcase.metadata.event.JobTiming;
import root.showcase.metadata.event.MetadataEventLogger;
import root.showcase.metadata.exception.PermanentMetadataException;
import root.showcase.metadata.exception.TransientMetadataException;
import root.showcase.metadata.metrics.UrlHost;
import root.showcase.metadata.security.UrlSafetyValidator;
import root.showcase.metadata.service.MetadataProcessor;
import root.showcase.metadata.service.MetadataUrls;
import io.netty.resolver.dns.DnsErrorCauseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

@Slf4j
@Service
@RequiredArgsConstructor
public class MetadataAsyncProcessor {

    private static final String RESULT_KEY_PREFIX = "metadata_result:";
    private static final Duration RESULT_TTL = Duration.ofHours(1);
    private static final String HTTP_PREFIX = "metadata http ";
    private static final String INVALID_URL = "invalid_url";

    private final MetadataProcessor processor;
    private final ObjectMapper objectMapper;
    private final RedisTemplate<String, String> redisTemplate;
    private final MetadataEventLogger eventLogger;
    private final UrlSafetyValidator urlSafetyValidator;
    private final MetadataWorkerProperties properties;
    private final Clock clock;

    /**
     * 큐에서 꺼낸 메타데이터 작업 1건을 비동기로 처리한다.
     *
     * <p>SSRF 차단 호스트는 fetch 전에 거르고, 본 fetch 는 분류된 예외에 따라 분기한다:
     * {@link TransientMetadataException} 은 {@code app.metadata.worker.max-retries}
     * 만큼 즉시 재시도(backoff 없음), {@link PermanentMetadataException} 은 retry 없이
     * 바로 실패 처리. 최종 실패라도 URL을 추출할 수 있으면 done 형식의 대체 결과(원본 URL + 호스트명 제목)를
     * 저장해 클라이언트가 링크를 저장할 수 있게 한다. 성공·재시도·실패 매 시도마다 이벤트 로그가 한 라인씩 남는다.
     * 최종 결과(success/failed)에는 enqueue→처리 시작(큐 대기),
     * 처리 시간, 시도 횟수를 함께 기록해 크롤링 지연 p95를 작업 단위로 집계할 수 있게 한다.
     * {@code enqueuedAt}이 없거나 잘못된 구버전 작업은 큐 대기를 측정 불가로 둔다.
     *
     * @param jobJson {@code {requestId, url, enqueuedAt}} 형태의 작업 JSON ({@code enqueuedAt}은 선택)
     * @return 처리 완료를 나타내는 CompletableFuture (실패해도 정상 완료로 반환)
     */
    @Async("metadataTaskExecutor")
    public CompletableFuture<Void> processJobAsync(String jobJson) {
        long startNanos = System.nanoTime();
        Instant startedAt = clock.instant();
        String requestId = null;
        String url = null;
        Long enqueuedAt = null;
        int attempts = 0;
        try {
            Map<String, String> job = objectMapper.readValue(jobJson, new TypeReference<>() {});
            requestId = job.getOrDefault("requestId", UUID.randomUUID().toString());
            url = job.get("url");
            enqueuedAt = parseEnqueuedAt(job.get("enqueuedAt"), requestId);
            String host = UrlHost.normalize(url);
            log.debug("metadata job 시작 - requestId={}, url={}", requestId, url);

            urlSafetyValidator.check(url);

            int maxAttempts = properties.maxRetries() + 1;
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                attempts = attempt;
                long attemptStart = System.nanoTime();
                try {
                    MetadataResponseDto dto = processor.fetchMetadata(url);
                    String resultJson = objectMapper.writeValueAsString(dto);
                    redisTemplate.opsForValue().set(RESULT_KEY_PREFIX + requestId, resultJson, RESULT_TTL);

                    eventLogger.recordFinalResult(requestId, host, MetadataEventLogger.Result.success,
                            JobTiming.of(enqueuedAt, startedAt, elapsed(startNanos), attempts), null);
                    return CompletableFuture.completedFuture(null);
                } catch (PermanentMetadataException p) {
                    throw p; // 즉시 실패 — 외곽 catch 가 failed 키 + 로그 일괄 처리
                } catch (TransientMetadataException tr) {
                    if (attempt >= maxAttempts) {
                        throw tr; // 재시도 소진 → 외곽 catch 가 failed 처리
                    }
                    log.info("metadata 재시도 - attempt={}/{}, requestId={}, host={}, reason={}",
                            attempt, maxAttempts, requestId, host, tr.getReason());
                    eventLogger.recordResult(requestId, host,
                            MetadataEventLogger.Result.retry, elapsed(attemptStart), tr.getReason());
                }
            }
        } catch (Exception e) {
            handleFailure(requestId, url, e, JobTiming.of(enqueuedAt, startedAt, elapsed(startNanos), attempts));
        }
        return CompletableFuture.completedFuture(null);
    }

    private void handleFailure(String requestId, String url, Exception e, JobTiming timing) {
        String host = UrlHost.normalize(url);
        String reason = classifyReason(e);

        if ("unknown".equals(reason)) {
            log.error("metadata 처리 중 예기치 못한 오류 - requestId={}, host={}", requestId, host, e);
        } else {
            log.warn("metadata 처리 실패 - requestId={}, host={}, reason={}", requestId, host, reason);
        }

        if (requestId != null) {
            Optional<String> linkedUrl = INVALID_URL.equals(reason) ? Optional.empty() : tryNormalize(url);
            if (linkedUrl.isPresent()) {
                writeFallbackResult(requestId, linkedUrl.get());
            } else {
                writeFailedResult(requestId, host, reason);
            }
        }
        eventLogger.recordFinalResult(requestId, host, MetadataEventLogger.Result.failed, timing, reason);
        if (INVALID_URL.equals(reason)) {
            eventLogger.recordInvalidInput(requestId, MetadataUrls.inputSample(url), url == null ? 0 : url.length());
        }
    }

    /**
     * 메타데이터 수집에 실패한 링크를 저장할 수 있도록 done 형식의 대체 결과를 기록한다.
     *
     * <p>공유 익스텐션은 done이 올 때까지 기다리므로, 실패도 원본 URL + 호스트명 제목으로 끝낸다.
     * 이벤트 로그는 호출 측에서 실제 결과(failed)대로 남긴다.
     *
     * @param requestId 요청 식별자
     * @param linkedUrl 정규화된 원본 URL
     */
    private void writeFallbackResult(String requestId, String linkedUrl) {
        MetadataResponseDto fallback = new MetadataResponseDto();
        fallback.setLinkedUrl(linkedUrl);
        fallback.setTitle(MetadataUrls.hostTitle(linkedUrl));
        try {
            String json = objectMapper.writeValueAsString(fallback);
            redisTemplate.opsForValue().set(RESULT_KEY_PREFIX + requestId, json, RESULT_TTL);
        } catch (JsonProcessingException e) {
            log.error("대체 결과 직렬화 실패 - requestId={}", requestId, e);
        }
    }

    private static Optional<String> tryNormalize(String url) {
        try {
            return Optional.of(MetadataUrls.normalize(url));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private void writeFailedResult(String requestId, String host, String reason) {
        Map<String, String> failed = new LinkedHashMap<>();
        failed.put("status", "failed");
        failed.put("reason", reason);
        failed.put("host", host);
        try {
            String json = objectMapper.writeValueAsString(failed);
            redisTemplate.opsForValue().set(RESULT_KEY_PREFIX + requestId, json, RESULT_TTL);
        } catch (JsonProcessingException e) {
            log.error("failed 결과 직렬화 실패 - requestId={}", requestId, e);
        }
    }

    private String classifyReason(Throwable e) {
        for (Throwable t = e; t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof PermanentMetadataException p) {
                return p.getReason();
            }
            if (t instanceof TransientMetadataException tr) {
                return tr.getReason();
            }
            if (t instanceof UnknownHostException || t instanceof DnsErrorCauseException) {
                return "dns_fail";
            }
            if (t instanceof TimeoutException) {
                return "timeout";
            }
            if (t instanceof IllegalArgumentException) {
                return "invalid_url";
            }
            if (t instanceof IllegalStateException) {
                String reason = classifyIllegalState(t.getMessage());
                if (reason != null) {
                    return reason;
                }
            }
        }
        return "unknown";
    }

    private String classifyIllegalState(String message) {
        if (message == null) {
            return null;
        }
        if (message.startsWith(HTTP_PREFIX)) {
            String code = message.substring(HTTP_PREFIX.length()).trim();
            if (code.startsWith("4")) {
                return "http_4xx";
            }
            if (code.startsWith("5")) {
                return "http_5xx";
            }
            return "http_error";
        }
        if (message.contains("empty html")) {
            return "empty_html";
        }
        return null;
    }

    private Long parseEnqueuedAt(String raw, String requestId) {
        if (raw == null) {
            return null; // 구버전 작업 — 큐 대기 측정 불가
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            log.debug("enqueuedAt 파싱 실패, 큐 대기 측정 생략 - requestId={}", requestId);
            return null;
        }
    }

    private Duration elapsed(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos);
    }
}
