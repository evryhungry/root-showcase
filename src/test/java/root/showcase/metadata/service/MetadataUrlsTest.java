package root.showcase.metadata.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetadataUrlsTest {

    @Test
    void normalize_shouldReturnPlainHttpsUrl() {
        assertThat(MetadataUrls.normalize("https://x.com/user/status/1"))
                .isEqualTo("https://x.com/user/status/1");
    }

    @Test
    void normalize_shouldExtractFirstUrlFromShareText() {
        String shareText = "[네이버 블로그] 제목입니다\nhttps://blog.naver.com/abc/123 공유";

        assertThat(MetadataUrls.normalize(shareText))
                .isEqualTo("https://blog.naver.com/abc/123");
    }

    @Test
    void normalize_shouldDecodeDoubleEncodedUrl() {
        String doubleEncoded = "https%253A%252F%252Fexample.com%252Fpath";

        assertThat(MetadataUrls.normalize(doubleEncoded))
                .isEqualTo("https://example.com/path");
    }

    @Test
    void normalize_shouldKeepQueryString() {
        assertThat(MetadataUrls.normalize("https://x.com/i/status/1?s=46&t=abc"))
                .isEqualTo("https://x.com/i/status/1?s=46&t=abc");
    }

    @Test
    void normalize_shouldRejectBlank() {
        assertThatThrownBy(() -> MetadataUrls.normalize("  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalize_shouldRejectNull() {
        assertThatThrownBy(() -> MetadataUrls.normalize(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalize_shouldRejectNonHttpScheme() {
        assertThatThrownBy(() -> MetadataUrls.normalize("ftp://example.com/file"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalize_shouldRejectTextWithoutUrl() {
        assertThatThrownBy(() -> MetadataUrls.normalize("링크 없는 공유 텍스트"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hostTitle_shouldStripWwwAndLowercase() {
        assertThat(MetadataUrls.hostTitle("https://WWW.Naver.com/abc")).isEqualTo("naver.com");
    }

    @Test
    void hostTitle_shouldKeepSubdomain() {
        assertThat(MetadataUrls.hostTitle("https://blog.naver.com/abc/123")).isEqualTo("blog.naver.com");
    }

    @Test
    void hostTitle_shouldReturnUrlWhenHostUnparseable() {
        assertThat(MetadataUrls.hostTitle("not a url")).isEqualTo("not a url");
    }


    @Test
    void normalize_shouldExtractUrlWhenTextHasStrayPercent() {
        assertThat(MetadataUrls.normalize("50% 할인 https://example.com/sale"))
                .isEqualTo("https://example.com/sale");
    }

    @Test
    void normalize_shouldKeepFirstDecodeWhenSecondDecodeFails() {
        String encodedOnce = "50%25 할인 https%3A%2F%2Fexample.com%2Fsale";

        assertThat(MetadataUrls.normalize(encodedOnce))
                .isEqualTo("https://example.com/sale");
    }

    @Test
    void inputSample_shouldMaskQueryString() {
        assertThat(MetadataUrls.inputSample("instagram://share?token=secret&u=1 끝"))
                .isEqualTo("instagram://share?*** 끝");
    }

    @Test
    void inputSample_shouldKeepQuestionMarkInPlainText() {
        assertThat(MetadataUrls.inputSample("이거 뭐야? 진짜")).isEqualTo("이거 뭐야? 진짜");
    }

    @Test
    void inputSample_shouldTruncateLongInput() {
        String sample = MetadataUrls.inputSample("가".repeat(500));

        assertThat(sample).hasSize(81).endsWith("…");
    }

    @Test
    void inputSample_shouldReturnEmptyForNull() {
        assertThat(MetadataUrls.inputSample(null)).isEmpty();
    }

    @Test
    void normalize_shouldDecodeEncodedUrlEvenWithStrayPercent() {
        assertThat(MetadataUrls.normalize("50% 할인 https%3A%2F%2Fexample.com%2Fsale"))
                .isEqualTo("https://example.com/sale");
    }

    @Test
    void inputSample_shouldMaskFragment() {
        assertThat(MetadataUrls.inputSample("myapp://callback#access_token=secret 끝"))
                .isEqualTo("myapp://callback#*** 끝");
    }

    @Test
    void inputSample_shouldMaskUserInfo() {
        assertThat(MetadataUrls.inputSample("ftp://user:pass@example.com/file"))
                .isEqualTo("ftp://***@example.com/file");
    }
}
