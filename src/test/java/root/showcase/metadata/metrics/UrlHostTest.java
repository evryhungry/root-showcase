package root.showcase.metadata.metrics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UrlHostTest {

    @Test
    void normalize_stripsWwwAndLowercases() {
        assertEquals("linkedin.com", UrlHost.normalize("https://www.LinkedIn.com/in/x"));
    }

    @Test
    void normalize_keepsHostWithoutWww() {
        assertEquals("instagram.com", UrlHost.normalize("https://instagram.com/reel/abc"));
    }

    @Test
    void normalize_lowercasesHost() {
        assertEquals("threads.net", UrlHost.normalize("https://www.Threads.NET/@user"));
    }

    @Test
    void normalize_returnsUnknown_whenNull() {
        assertEquals("unknown", UrlHost.normalize(null));
    }

    @Test
    void normalize_returnsUnknown_whenBlank() {
        assertEquals("unknown", UrlHost.normalize("   "));
    }

    @Test
    void normalize_returnsUnknown_whenInvalidUrl() {
        assertEquals("unknown", UrlHost.normalize("not a valid url"));
    }

    @Test
    void normalize_returnsUnknown_whenNoHost() {
        assertEquals("unknown", UrlHost.normalize("linkedin.com/in/x"));
    }
}
