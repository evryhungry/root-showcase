package root.showcase.metadata.security;

import root.showcase.metadata.exception.PermanentMetadataException;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class UrlSafetyValidator {

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private static final Set<String> DENY_HOSTS = Set.of(
            "localhost",
            "metadata.google.internal",
            "metadata.aws.internal"
    );

    private static final List<Cidr> BLOCKED_CIDRS = List.of(
            Cidr.parse("127.0.0.0/8"),     // IPv4 loopback
            Cidr.parse("10.0.0.0/8"),      // RFC1918 private
            Cidr.parse("172.16.0.0/12"),   // RFC1918 private
            Cidr.parse("192.168.0.0/16"),  // RFC1918 private
            Cidr.parse("169.254.0.0/16"),  // link-local (AWS/GCP metadata)
            Cidr.parse("::1/128"),         // IPv6 loopback
            Cidr.parse("fc00::/7")         // IPv6 unique local (ULA)
    );

    private final HostResolver resolver;

    public UrlSafetyValidator() {
        this(InetAddress::getAllByName);
    }

    UrlSafetyValidator(HostResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * 주어진 URL이 SSRF 차단 대역으로 향하는지 검사한다.
     *
     * <p>URL 파싱 실패·DNS 미해석은 통과시켜 후속 {@code MetadataProcessor} 가
     * 각각 {@code invalid_url}/{@code dns_fail}로 분류하도록 위임한다. 차단 시
     * reason은 {@code blocked_host}, message는 호스트만 포함(path/query 미포함).
     *
     * @param url 검사 대상 URL (원본 또는 정규화 전)
     * @throws PermanentMetadataException 호스트가 deny-list 또는 차단 CIDR로 해석될 때
     */
    public void check(String url) {
        String host = extractHost(url);
        if (host == null) return;
        host = host.toLowerCase(Locale.ROOT);

        if (DENY_HOSTS.contains(host)) {
            throw blocked(host);
        }

        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            return; // 후속 fetcher 가 dns_fail 로 분류
        }
        if (addresses == null) return;

        for (InetAddress addr : addresses) {
            for (Cidr cidr : BLOCKED_CIDRS) {
                if (cidr.contains(addr)) {
                    throw blocked(host);
                }
            }
        }
    }

    private static String extractHost(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            URI u = URI.create(url.trim());
            String h = u.getHost();
            return (h == null || h.isBlank()) ? null : h;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static PermanentMetadataException blocked(String host) {
        return new PermanentMetadataException("blocked_host", "blocked host: " + host);
    }

    private record Cidr(byte[] network, int prefix) {
        static Cidr parse(String spec) {
            int slash = spec.indexOf('/');
            String addr = spec.substring(0, slash);
            int prefix = Integer.parseInt(spec.substring(slash + 1));
            try {
                return new Cidr(InetAddress.getByName(addr).getAddress(), prefix);
            } catch (UnknownHostException e) {
                throw new IllegalStateException("invalid CIDR literal: " + spec, e);
            }
        }

        boolean contains(InetAddress addr) {
            byte[] target = addr.getAddress();
            if (target.length != network.length) return false; // IPv4 vs IPv6 mismatch
            int fullBytes = prefix / 8;
            int remainingBits = prefix % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (target[i] != network[i]) return false;
            }
            if (remainingBits > 0 && fullBytes < network.length) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                if ((target[fullBytes] & mask) != (network[fullBytes] & mask)) return false;
            }
            return true;
        }
    }
}
