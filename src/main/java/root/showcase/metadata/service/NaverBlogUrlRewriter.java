package root.showcase.metadata.service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NaverBlogUrlRewriter {

    private static final Pattern DESKTOP_POST = Pattern.compile(
            "^https?://(?:www\\.)?blog\\.naver\\.com/([A-Za-z0-9_-]+)/(\\d+)/?(?:[?#].*)?$");

    private NaverBlogUrlRewriter() {
    }

    /**
     * 네이버 블로그 PC 글 URL을 같은 글의 모바일 URL로 바꾼다.
     *
     * <p>PC 글 페이지는 본문을 iframe으로 불러와 글 제목·썸네일이 없으므로 fetch 시에만 모바일 URL을 쓴다.
     * {@code PostView.naver}·모바일 URL·블로그 홈 등 대상이 아닌 URL은 빈 값을 돌려준다.
     *
     * @param url 정규화된 URL
     * @return 변환된 모바일 URL, 대상이 아니면 빈 값
     */
    public static Optional<String> toMobile(String url) {
        if (url == null) {
            return Optional.empty();
        }
        Matcher m = DESKTOP_POST.matcher(url);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of("https://m.blog.naver.com/" + m.group(1) + "/" + m.group(2));
    }
}
