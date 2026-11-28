package root.showcase.metadata.service;

import root.showcase.metadata.metrics.UrlHost;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MetadataUrls {

    private static final Pattern URL_PATTERN = Pattern.compile("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)");
    private static final Pattern QUERY_OR_FRAGMENT_PATTERN = Pattern.compile("([?#])\\S+");
    private static final Pattern USER_INFO_PATTERN = Pattern.compile("://[^\\s/@]+@");
    private static final Pattern STRAY_PERCENT_PATTERN = Pattern.compile("%(?![0-9A-Fa-f]{2})");
    private static final String UNKNOWN_HOST = "unknown";
    private static final int INPUT_SAMPLE_MAX_LENGTH = 80;

    private MetadataUrls() {
    }

    /**
     * 사용자가 보낸 원본 문자열에서 fetch 가능한 http(s) URL을 추출한다.
     *
     * <p>이중 인코딩을 두 번 디코딩으로 해제한 뒤, 공유 텍스트 안에 섞인 첫 번째 http(s) URL을 고른다.
     * "50% 할인"처럼 인코딩이 아닌 {@code %}는 문자 그대로 두고 나머지만 디코딩한다.
     *
     * @param raw 사용자가 보낸 원본 문자열 (URL 또는 URL이 포함된 공유 텍스트)
     * @return 정규화된 http(s) URL
     * @throws IllegalArgumentException 비어 있거나 http(s) URL을 찾지 못한 경우
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("empty url");
        }

        String s2 = decodeLeniently(decodeLeniently(raw));

        Matcher m = URL_PATTERN.matcher(s2);
        if (!m.find()) {
            throw new IllegalArgumentException("no http/https url found");
        }
        URI u = URI.create(m.group(1).trim());
        if (u.getHost() == null || !(u.getScheme().equals("http") || u.getScheme().equals("https"))) {
            throw new IllegalArgumentException("invalid http/https URL");
        }
        return u.toString();
    }

    /**
     * URL을 추출하지 못한 입력을 로그에 남길 수 있는 형태로 줄인다.
     *
     * <p>토큰이 실릴 수 있는 query({@code ?} 뒤)·fragment({@code #} 뒤)·계정 정보({@code user:pass@})는 가리고,
     * 앞 80자까지만 남긴다.
     *
     * @param raw 사용자가 보낸 원본 문자열
     * @return 민감한 부분을 가리고 길이를 제한한 문자열, null이면 빈 문자열
     */
    public static String inputSample(String raw) {
        if (raw == null) {
            return "";
        }
        String masked = USER_INFO_PATTERN.matcher(raw).replaceAll("://***@");
        masked = QUERY_OR_FRAGMENT_PATTERN.matcher(masked).replaceAll("$1***");
        if (masked.length() <= INPUT_SAMPLE_MAX_LENGTH) {
            return masked;
        }
        return masked.substring(0, INPUT_SAMPLE_MAX_LENGTH) + "…";
    }

    private static String decodeLeniently(String s) {
        // 인코딩이 아닌 %는 %25로 바꿔 디코딩 후에도 문자 그대로 남게 한다 (URLDecoder 예외 방지)
        String escaped = STRAY_PERCENT_PATTERN.matcher(s).replaceAll("%25");
        return URLDecoder.decode(escaped, StandardCharsets.UTF_8);
    }

    /**
     * 메타데이터가 없을 때 쓸 대체 제목으로 URL의 호스트명을 만든다.
     *
     * @param url 대상 URL
     * @return {@code www.}를 뗀 소문자 호스트, 호스트를 구할 수 없으면 url 그대로
     */
    public static String hostTitle(String url) {
        String host = UrlHost.normalize(url);
        return UNKNOWN_HOST.equals(host) ? url : host;
    }
}
