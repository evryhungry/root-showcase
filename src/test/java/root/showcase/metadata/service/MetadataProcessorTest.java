package root.showcase.metadata.service;

import root.showcase.metadata.dto.MetadataResponseDto;
import root.showcase.metadata.exception.PermanentMetadataException;
import root.showcase.metadata.exception.TransientMetadataException;
import root.showcase.metadata.security.UrlSafetyValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetadataProcessorTest {

    private ExchangeFunction exchangeFunction;
    private ThumbnailStoreService thumbnailSvc;
    private UrlSafetyValidator urlSafetyValidator;
    private WebClient webClient;
    private MetadataProcessor processor;

    @BeforeEach
    void setUp() {
        exchangeFunction = mock(ExchangeFunction.class);
        thumbnailSvc = mock(ThumbnailStoreService.class);
        urlSafetyValidator = mock(UrlSafetyValidator.class);
        webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();
        processor = new MetadataProcessor(webClient, thumbnailSvc, urlSafetyValidator, 4000L);
    }

    private void respondWith(HttpStatusCode status, String body, MediaType contentType) {
        ClientResponse response = ClientResponse.create(status)
                .header("Content-Type", contentType.toString())
                .body(body)
                .build();
        when(exchangeFunction.exchange(any())).thenReturn(Mono.just(response));
    }

    private String requestedUrl() {
        ArgumentCaptor<ClientRequest> captor = ArgumentCaptor.forClass(ClientRequest.class);
        verify(exchangeFunction).exchange(captor.capture());
        return captor.getValue().url().toString();
    }

    private void respondWithError(Throwable t) {
        when(exchangeFunction.exchange(any())).thenReturn(Mono.error(t));
    }

    @Test
    void invalidUrl_throwsPermanentWithInvalidUrlReason() {
        assertThatThrownBy(() -> processor.fetchMetadata(""))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> assertThat(((PermanentMetadataException) e).getReason())
                        .isEqualTo("invalid_url"));
    }

    @Test
    void noHttpScheme_throwsPermanentWithInvalidUrlReason() {
        assertThatThrownBy(() -> processor.fetchMetadata("ftp://example.com/file"))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> assertThat(((PermanentMetadataException) e).getReason())
                        .isEqualTo("invalid_url"));
    }

    @Test
    void http4xx_throwsPermanentWithHttp4xxReason() {
        respondWith(HttpStatus.NOT_FOUND, "", MediaType.TEXT_HTML);

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> assertThat(((PermanentMetadataException) e).getReason())
                        .isEqualTo("http_4xx"));
    }

    @Test
    void http5xx_throwsTransientWithHttp5xxReason() {
        respondWith(HttpStatus.BAD_GATEWAY, "", MediaType.TEXT_HTML);

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(TransientMetadataException.class)
                .satisfies(e -> assertThat(((TransientMetadataException) e).getReason())
                        .isEqualTo("http_5xx"));
    }

    @Test
    void timeout_throwsTransientWithTimeoutReason() {
        respondWithError(new TimeoutException("test timeout"));

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(TransientMetadataException.class)
                .satisfies(e -> assertThat(((TransientMetadataException) e).getReason())
                        .isEqualTo("timeout"));
    }

    @Test
    void ioException_throwsTransient() {
        respondWithError(new IOException("connection reset"));

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(TransientMetadataException.class);
    }

    @Test
    void unknownHost_throwsPermanentWithDnsFailReason() {
        respondWithError(new UnknownHostException("no-such-host"));

        assertThatThrownBy(() -> processor.fetchMetadata("https://no-such-host.test"))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> assertThat(((PermanentMetadataException) e).getReason())
                        .isEqualTo("dns_fail"));
    }

    @Test
    void emptyBody_throwsTransientWithEmptyHtmlReason() {
        respondWith(HttpStatus.OK, "", MediaType.TEXT_HTML);

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(TransientMetadataException.class)
                .satisfies(e -> assertThat(((TransientMetadataException) e).getReason())
                        .isEqualTo("empty_html"));
    }

    @Test
    void successfulFetch_returnsDtoWithParsedFields() {
        String html = "<html><head>"
                + "<title>Hello</title>"
                + "<meta property=\"og:site_name\" content=\"Example\"/>"
                + "</head><body></body></html>";
        respondWith(HttpStatus.OK, html, MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://example.com");

        assertThat(dto.getTitle()).isEqualTo("Hello");
        assertThat(dto.getSiteName()).isEqualTo("Example");
        assertThat(dto.getLinkedUrl()).isEqualTo("https://example.com");
    }

    @Test
    void fetchMetadata_shouldFetchMobileUrlForNaverBlogPost() {
        String html = "<html><head><title>글 제목 : 네이버 블로그</title>"
                + "<meta property=\"og:image\" content=\"https://blogthumb.pstatic.net/a.jpg\"/>"
                + "</head></html>";
        respondWith(HttpStatus.OK, html, MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://blog.naver.com/abc/123");

        assertThat(requestedUrl()).isEqualTo("https://m.blog.naver.com/abc/123");
        assertThat(dto.getLinkedUrl()).isEqualTo("https://blog.naver.com/abc/123");
        assertThat(dto.getTitle()).isEqualTo("글 제목 : 네이버 블로그");
        assertThat(dto.getThumbnail()).isEqualTo("https://blogthumb.pstatic.net/a.jpg");
        verify(urlSafetyValidator).check("https://m.blog.naver.com/abc/123");
    }

    @Test
    void fetchMetadata_shouldNotRecheckSafetyForUnchangedUrl() {
        respondWith(HttpStatus.OK, "<html><head><title>Hi</title></head></html>", MediaType.TEXT_HTML);

        processor.fetchMetadata("https://example.com/a");

        assertThat(requestedUrl()).isEqualTo("https://example.com/a");
        verify(urlSafetyValidator, never()).check(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void fetchMetadata_shouldResolveRelativeThumbnailAgainstFetchedUrl() {
        String html = "<html><head><title>T</title>"
                + "<meta property=\"og:image\" content=\"/img/a.png\"/></head></html>";
        respondWith(HttpStatus.OK, html, MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://blog.naver.com/abc/123");

        assertThat(dto.getThumbnail()).isEqualTo("https://m.blog.naver.com/img/a.png");
    }

    @Test
    void fetchMetadata_shouldUseOgTitleWhenTitleBlank() {
        String html = "<html><head><title> </title>"
                + "<meta property=\"og:title\" content=\"삼육대학교 : 네이버\"/></head></html>";
        respondWith(HttpStatus.OK, html, MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://map.naver.com/p/entry/place/1");

        assertThat(dto.getTitle()).isEqualTo("삼육대학교 : 네이버");
    }

    @Test
    void fetchMetadata_shouldUseHostWhenNoTitleAtAll() {
        respondWith(HttpStatus.OK, "<html><head></head><body>app</body></html>", MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://www.map.naver.com/p/entry/place/1");

        assertThat(dto.getTitle()).isEqualTo("map.naver.com");
    }

    @Test
    void fetchMetadata_shouldDecodeMs949Html() {
        Charset ms949 = Charset.forName("MS949");
        byte[] body = "<html><head><title>중고나라 : 네이버 카페</title></head></html>".getBytes(ms949);
        ClientResponse response = ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", "text/html;charset=MS949")
                .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(body)))
                .build();
        when(exchangeFunction.exchange(any())).thenReturn(Mono.just(response));

        MetadataResponseDto dto = processor.fetchMetadata("https://cafe.naver.com/joonggonara");

        assertThat(dto.getTitle()).isEqualTo("중고나라 : 네이버 카페");
    }

    @Test
    void fetchMetadata_shouldTimeoutWithConfiguredDuration() {
        processor = new MetadataProcessor(webClient, thumbnailSvc, urlSafetyValidator, 50L);
        when(exchangeFunction.exchange(any())).thenReturn(Mono.never());

        assertThatThrownBy(() -> processor.fetchMetadata("https://example.com"))
                .isInstanceOf(TransientMetadataException.class)
                .satisfies(e -> assertThat(((TransientMetadataException) e).getReason())
                        .isEqualTo("timeout"));
    }

    private static final String INSTAGRAM_HTML = "<html><head><title>Instagram</title>"
            + "<meta property=\"og:site_name\" content=\"Instagram\"/>"
            + "<meta property=\"og:image\" content=\"https://cdn.instagram.com/a.jpg\"/></head></html>";

    @Test
    void fetchMetadata_shouldUploadThumbnailWithinRemainingBudget() {
        respondWith(HttpStatus.OK, INSTAGRAM_HTML, MediaType.TEXT_HTML);
        when(thumbnailSvc.saveThumbnailFromUrl(anyString(), any(java.time.Duration.class)))
                .thenReturn("https://s3/thumb.jpg");

        MetadataResponseDto dto = processor.fetchMetadata("https://www.instagram.com/p/abc");

        ArgumentCaptor<java.time.Duration> budget = ArgumentCaptor.forClass(java.time.Duration.class);
        verify(thumbnailSvc).saveThumbnailFromUrl(org.mockito.ArgumentMatchers.eq("https://cdn.instagram.com/a.jpg"), budget.capture());
        assertThat(budget.getValue()).isPositive().isLessThanOrEqualTo(java.time.Duration.ofMillis(4000));
        assertThat(dto.getThumbnail()).isEqualTo("https://s3/thumb.jpg");
    }

    @Test
    void fetchMetadata_shouldSkipUploadWhenBudgetNearlyExhausted() {
        processor = new MetadataProcessor(webClient, thumbnailSvc, urlSafetyValidator, 100L);
        respondWith(HttpStatus.OK, INSTAGRAM_HTML, MediaType.TEXT_HTML);

        MetadataResponseDto dto = processor.fetchMetadata("https://www.instagram.com/p/abc");

        verify(thumbnailSvc, never()).saveThumbnailFromUrl(anyString(), any(java.time.Duration.class));
        assertThat(dto.getThumbnail()).isEqualTo("https://cdn.instagram.com/a.jpg");
    }
}
