package root.showcase.metadata.metrics;

import java.net.URI;

public final class UrlHost {

    private static final String UNKNOWN = "unknown";

    private UrlHost() {
    }

    /**
     * URL에서 호스트를 추출해 정규화한다 ({@code www.} 제거 + 소문자 변환).
     *
     * @param url 정규화할 URL 문자열
     * @return 정규화된 호스트, 파싱에 실패하거나 호스트가 없으면 {@code "unknown"}
     */
    public static String normalize(String url) {
        if (url == null || url.isBlank()) {
            return UNKNOWN;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            if (host == null || host.isBlank()) {
                return UNKNOWN;
            }
            host = host.toLowerCase();
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (RuntimeException e) {
            return UNKNOWN;
        }
    }
}
