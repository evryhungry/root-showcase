package root.showcase.metadata.service;

import root.showcase.metadata.dto.MetadataResponseDto;
import root.showcase.metadata.exception.PermanentMetadataException;
import root.showcase.metadata.exception.TransientMetadataException;
import root.showcase.metadata.security.UrlSafetyValidator;
import io.netty.resolver.dns.DnsErrorCauseException;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

@Service
@Slf4j
public class MetadataProcessor {
    private static final Duration MIN_THUMBNAIL_BUDGET = Duration.ofMillis(200);

    private final WebClient defaultClient;                 // HTML 받아올 클라이언트
    private final ThumbnailStoreService thumbnailSvc;   // 동기 서비스
    private final UrlSafetyValidator urlSafetyValidator;
    private final Duration fetchTimeout;

    public MetadataProcessor(@Qualifier("defaultClient") WebClient defaultClient,
                             ThumbnailStoreService thumbnailSvc,
                             UrlSafetyValidator urlSafetyValidator,
                             @Value("${app.metadata.fetch-timeout-ms:4000}") long fetchTimeoutMs) {
        this.defaultClient = defaultClient;
        this.thumbnailSvc = thumbnailSvc;
        this.urlSafetyValidator = urlSafetyValidator;
        this.fetchTimeout = Duration.ofMillis(fetchTimeoutMs);
    }

    /**
     * 주어진 URL의 메타데이터를 가져와 DTO로 반환한다.
     *
     * <p>네이버 블로그 PC 글은 같은 글의 모바일 URL로 가져오되(SSRF 재검사), 응답의 {@code linkedUrl}은
     * 원본 URL을 유지한다. 제목이 비면 og:title → 호스트명 순으로 채운다.
     * Instagram/Threads 썸네일 S3 업로드도 fetch 시작부터 {@code fetch-timeout-ms} 예산 안에서 하고,
     * 남은 시간이 부족하면 업로드를 건너뛰고 원본 썸네일을 쓴다.
     *
     * <p>실패는 재시도 가능 여부에 따라 분류해 던진다:
     * <ul>
     *   <li>잘못된 URL · 4xx · DNS 실패 · 차단 호스트로 바뀐 URL → {@link PermanentMetadataException}</li>
     *   <li>5xx · timeout · IOException · 빈 HTML → {@link TransientMetadataException}</li>
     * </ul>
     *
     * @param rawUrl 사용자가 보낸 원본 URL 문자열
     * @return 파싱된 메타데이터
     * @throws PermanentMetadataException 재시도 무의미한 실패
     * @throws TransientMetadataException 재시도 가능 실패
     */
    public MetadataResponseDto fetchMetadata(String rawUrl) {
        String url;
        try {
            url = MetadataUrls.normalize(rawUrl);
        } catch (IllegalArgumentException e) {
            throw new PermanentMetadataException("invalid_url", e.getMessage(), e);
        }

        String fetchUrl = NaverBlogUrlRewriter.toMobile(url).orElse(url);
        if (!fetchUrl.equals(url)) {
            urlSafetyValidator.check(fetchUrl);
        }

        long startNanos = System.nanoTime();
        String html = defaultClient.get()
                .uri(fetchUrl)
                .headers(h -> {
                    h.set("User-Agent", "Mozilla/5.0 (compatible; RootBot/1.0)");
                    h.set("Accept-Language", "ko, en;q=0.8");
                })
                .exchangeToMono(res -> {
                    int code = res.statusCode().value();
                    if (res.statusCode().is4xxClientError()) {
                        return res.releaseBody().then(Mono.error(
                                new PermanentMetadataException("http_4xx", "metadata http " + code)));
                    }
                    if (res.statusCode().is5xxServerError()) {
                        return res.releaseBody().then(Mono.error(
                                new TransientMetadataException("http_5xx", "metadata http " + code)));
                    }

                    String ctype = res.headers().contentType()
                            .map(MediaType::toString)
                            .orElse("application/octet-stream");
                    if (ctype.contains("text/html") || ctype.contains("application/xhtml+xml")) {
                        return res.bodyToMono(String.class);
                    }

                    return res.bodyToMono(byte[].class)
                            .map(bytes -> {
                                String head = new String(bytes, 0, Math.min(4096, bytes.length),
                                        StandardCharsets.UTF_8).toLowerCase();
                                if (head.contains("<html") || head.contains("<!doctype html")) {
                                    return new String(bytes, StandardCharsets.UTF_8);
                                }
                                return "";
                            });
                })
                .timeout(fetchTimeout)
                .onErrorMap(this::classifyWebClientError)
                .block();

        if (html == null || html.isBlank()) {
            throw new TransientMetadataException("empty_html", "empty html response");
        }

        Document doc = Jsoup.parse(Objects.requireNonNull(html));
        String title = doc.title();
        String description = firstNonEmpty(
                doc.select("meta[name=description]").attr("content"),
                doc.select("meta[property=og:description]").attr("content")
        );
        if ("Instagram".equals(title) && description != null && !description.isBlank()) {
            var m = Pattern.compile("\"([^\"]*?)\\n").matcher(description);
            if (m.find()) title = m.group(1);
        }
        if (!StringUtils.hasText(title)) {
            title = firstNonEmpty(doc.select("meta[property=og:title]").attr("content"), MetadataUrls.hostTitle(url));
        }
        String siteName = doc.select("meta[property=og:site_name]").attr("content");

        String thumb = doc.select("meta[property=og:image]").attr("content");
        if (thumb.isEmpty()) {
            thumb = Optional.ofNullable(doc.select("img").first())
                    .map(el -> el.attr("src"))
                    .orElse(null);
        }
        if (thumb != null && !thumb.startsWith("http")) {
            thumb = resolve(fetchUrl, thumb);
        }

        String finalThumb = null;
        if (StringUtils.hasText(thumb)) {
            if ("Instagram".equalsIgnoreCase(siteName) || "Threads".equalsIgnoreCase(siteName)) {
                Duration remaining = fetchTimeout.minusNanos(System.nanoTime() - startNanos);
                if (remaining.compareTo(MIN_THUMBNAIL_BUDGET) < 0) {
                    log.info("[meta] thumbnail upload skipped, budget left {}ms", remaining.toMillis());
                    finalThumb = thumb;
                } else {
                    try {
                        finalThumb = thumbnailSvc.saveThumbnailFromUrl(thumb, remaining); // 동기, 남은 예산 안에서
                    } catch (Exception e) {
                        log.warn("[meta] upload failed, fallback to original thumb: {}", e.toString());
                        finalThumb = thumb;
                    }
                }
            } else {
                finalThumb = thumb;
            }
        }

        MetadataResponseDto dto = new MetadataResponseDto();
        dto.setLinkedUrl(url);
        dto.setTitle(title);
        dto.setSiteName(siteName);
        dto.setThumbnail(finalThumb);
        return dto;
    }

    /**
     * WebClient 파이프라인에서 떨어진 원시 예외를 재시도 분류 sentinel로 매핑한다.
     *
     * @param t 원시 예외 (TimeoutException, IOException, DNS 관련 등)
     * @return Permanent/Transient sentinel 또는 이미 분류된 예외 그대로
     */
    private Throwable classifyWebClientError(Throwable t) {
        if (t instanceof PermanentMetadataException || t instanceof TransientMetadataException) {
            return t;
        }
        if (t instanceof TimeoutException) {
            return new TransientMetadataException("timeout", "request timed out", t);
        }
        if (hasCause(t, UnknownHostException.class) || hasCause(t, DnsErrorCauseException.class)) {
            return new PermanentMetadataException("dns_fail", "dns lookup failed", t);
        }
        if (t instanceof IOException || hasCause(t, IOException.class)) {
            return new TransientMetadataException("io_error",
                    t.getMessage() != null ? t.getMessage() : t.toString(), t);
        }
        return new TransientMetadataException("unknown",
                t.getMessage() != null ? t.getMessage() : t.toString(), t);
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (type.isInstance(c)) return true;
            if (c.getCause() == c) break;
        }
        return false;
    }

    private static String firstNonEmpty(String a, String b) {
        if (StringUtils.hasText(a)) return a;
        if (StringUtils.hasText(b)) return b;
        return null;
    }
    private static String resolve(String base, String rel) {
        try { return new URL(new URL(base), rel).toString(); }
        catch (Exception e) { return rel; }
    }
}
