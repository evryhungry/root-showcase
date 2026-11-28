package root.showcase.metadata.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NaverBlogUrlRewriterTest {

    @Test
    void toMobile_shouldRewriteDesktopPostUrl() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com/naverofficial/224464411656"))
                .contains("https://m.blog.naver.com/naverofficial/224464411656");
    }

    @Test
    void toMobile_shouldAcceptWwwAndHttp() {
        assertThat(NaverBlogUrlRewriter.toMobile("http://www.blog.naver.com/abc_1-2/123"))
                .contains("https://m.blog.naver.com/abc_1-2/123");
    }

    @Test
    void toMobile_shouldDropQueryFragmentAndTrailingSlash() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com/abc/123?trackingCode=x#comment"))
                .contains("https://m.blog.naver.com/abc/123");
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com/abc/123/"))
                .contains("https://m.blog.naver.com/abc/123");
    }

    @Test
    void toMobile_shouldIgnorePostViewUrl() {
        assertThat(NaverBlogUrlRewriter.toMobile(
                "https://blog.naver.com/PostView.naver?blogId=abc&logNo=123")).isEmpty();
    }

    @Test
    void toMobile_shouldIgnoreMobileUrl() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://m.blog.naver.com/abc/123")).isEmpty();
    }

    @Test
    void toMobile_shouldIgnoreBlogHome() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com/abc")).isEmpty();
    }

    @Test
    void toMobile_shouldIgnoreNonNumericLogNo() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com/abc/category")).isEmpty();
    }

    @Test
    void toMobile_shouldIgnoreOtherHosts() {
        assertThat(NaverBlogUrlRewriter.toMobile("https://blog.naver.com.evil.com/abc/123")).isEmpty();
        assertThat(NaverBlogUrlRewriter.toMobile("https://cafe.naver.com/abc/123")).isEmpty();
        assertThat(NaverBlogUrlRewriter.toMobile("https://evil.com/blog.naver.com/abc/123")).isEmpty();
    }

    @Test
    void toMobile_shouldIgnoreNull() {
        assertThat(NaverBlogUrlRewriter.toMobile(null)).isEmpty();
    }
}
