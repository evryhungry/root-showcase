package root.showcase.metadata.security;

import root.showcase.metadata.exception.PermanentMetadataException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlSafetyValidatorTest {

    private static UrlSafetyValidator.HostResolver resolver(String expectedHost, String... ips) {
        return host -> {
            if (!host.equalsIgnoreCase(expectedHost)) {
                throw new UnknownHostException(host);
            }
            InetAddress[] addrs = new InetAddress[ips.length];
            for (int i = 0; i < ips.length; i++) {
                addrs[i] = InetAddress.getByName(ips[i]);
            }
            return addrs;
        };
    }

    private static void assertBlocked(UrlSafetyValidator v, String url, String expectedHostInMessage) {
        assertThatThrownBy(() -> v.check(url))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> {
                    PermanentMetadataException p = (PermanentMetadataException) e;
                    assertThat(p.getReason()).isEqualTo("blocked_host");
                    assertThat(p.getMessage()).contains(expectedHostInMessage);
                });
    }

    @Test
    void blocksLoopbackIPv4_127_0_0_1() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("internal.example.com", "127.0.0.1"));
        assertBlocked(v, "https://internal.example.com/admin", "internal.example.com");
    }

    @Test
    void blocksPrivateRange10() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("intra.test", "10.5.6.7"));
        assertBlocked(v, "https://intra.test/api", "intra.test");
    }

    @Test
    void blocksPrivateRange172_16() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("intra.test", "172.20.0.1"));
        assertBlocked(v, "https://intra.test/", "intra.test");
    }

    @Test
    void blocksPrivateRange192_168() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("router.local", "192.168.1.1"));
        assertBlocked(v, "https://router.local/", "router.local");
    }

    @Test
    void blocksLinkLocalAwsMetadata_169_254() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("any.host", "169.254.169.254"));
        assertBlocked(v, "http://any.host/latest/meta-data/", "any.host");
    }

    @Test
    void blocksIPv6Loopback() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("v6.local", "::1"));
        assertBlocked(v, "http://v6.local/", "v6.local");
    }

    @Test
    void blocksIPv6UniqueLocal_fc00() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("v6.ula", "fc00::1"));
        assertBlocked(v, "http://v6.ula/", "v6.ula");
    }

    @Test
    void blocksDenyListedHostname_localhost_withoutDnsLookup() {
        UrlSafetyValidator v = new UrlSafetyValidator(h -> {
            throw new AssertionError("resolver should not be called for deny-listed host");
        });
        assertBlocked(v, "http://localhost:8080/", "localhost");
    }

    @Test
    void blocksDenyListedHostname_metadataGoogleInternal() {
        UrlSafetyValidator v = new UrlSafetyValidator(h -> {
            throw new AssertionError("resolver should not be called for deny-listed host");
        });
        assertBlocked(v, "http://metadata.google.internal/", "metadata.google.internal");
    }

    @Test
    void allowsNormalPublicIPv4() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("example.com", "93.184.216.34"));
        assertThatCode(() -> v.check("https://example.com/page")).doesNotThrowAnyException();
    }

    @Test
    void blocksIfAnyResolvedIPMatchesPrivateRange() {
        UrlSafetyValidator v = new UrlSafetyValidator(
                resolver("dual.test", "93.184.216.34", "10.0.0.5"));
        assertBlocked(v, "https://dual.test/", "dual.test");
    }

    @Test
    void unknownHost_passesThrough_letFetcherClassifyAsDnsFail() {
        UrlSafetyValidator v = new UrlSafetyValidator(h -> {
            throw new UnknownHostException(h);
        });
        assertThatCode(() -> v.check("https://no-such-host.test/")).doesNotThrowAnyException();
    }

    @Test
    void reasonMessageDoesNotLeakPathOrQuery() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("internal.example.com", "127.0.0.1"));
        assertThatThrownBy(() -> v.check("https://internal.example.com/secret/path?token=abc"))
                .isInstanceOf(PermanentMetadataException.class)
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("internal.example.com");
                    assertThat(e.getMessage())
                            .doesNotContain("/secret")
                            .doesNotContain("token")
                            .doesNotContain("abc");
                });
    }

    @Test
    void invalidUrl_passesThrough_letNormalizerReject() {
        UrlSafetyValidator v = new UrlSafetyValidator(h -> {
            throw new AssertionError("resolver should not be called for unparseable url");
        });
        assertThatCode(() -> v.check("not a url at all")).doesNotThrowAnyException();
    }

    @Test
    void normalizesHostToLowercase() {
        UrlSafetyValidator v = new UrlSafetyValidator(resolver("internal.example.com", "127.0.0.1"));
        assertBlocked(v, "https://Internal.Example.COM/", "internal.example.com");
    }
}
