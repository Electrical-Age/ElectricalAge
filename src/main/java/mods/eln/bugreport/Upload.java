package mods.eln.bugreport;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Sends a report to the bug report service (bugcatcher, format v1): one POST of the zip, answered with the report's ID.
 * No redirect is followed and nothing is tried twice. Of an answer only the status, a sane Retry-After and an ID of the
 * right form are used.
 */
final class Upload {
    private Upload() {
    }

    private static final Pattern ID = Pattern.compile("[A-Z]{2,8}-[2-9A-HJKMNP-Z]{8}");

    /** The ID the report got, or why there is none: the HTTP status (0: no answer) and how long to wait (s; 0: unknown). */
    record Result(String id, int status, long retryAfter) {
    }

    /** The service's address, if it is one a report may be sent to: https, or this machine (tests). */
    static URI address(String url) {
        try {
            URI u = new URI(url.trim());
            if (u.getHost() == null || u.getUserInfo() != null) return null;
            boolean here = u.getHost().equals("localhost") || u.getHost().equals("127.0.0.1");
            return "https".equals(u.getScheme()) || here && "http".equals(u.getScheme()) ? u : null;
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    /** Blocks until the service has answered (off the server thread). */
    static Result send(URI to, byte[] zip, String version, String commit, Duration timeout) {
        HttpRequest q = HttpRequest.newBuilder(to).timeout(timeout)
            .header("Content-Type", "application/zip")
            .header("X-Report-Version", headerText(version)).header("X-Report-Commit", headerText(commit))
            .POST(HttpRequest.BodyPublishers.ofByteArray(zip)).build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15)).build()) {
            HttpResponse<InputStream> a = client.send(q, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = a.body()) {
                if (a.statusCode() == 201) {
                    String id = new String(in.readNBytes(64), StandardCharsets.US_ASCII).trim();
                    if (ID.matcher(id).matches()) return new Result(id, 201, 0);
                }
            } finally {
                client.shutdownNow();   // (an answer that never ends must not hold up close)
            }
            return new Result(null, a.statusCode(), seconds(a.headers().firstValue("Retry-After").orElse("")));
        } catch (IOException e) {
            return new Result(null, 0, 0);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(null, 0, 0);
        }
    }

    static String headerText(String s) {
        s = s.replaceAll("[^A-Za-z0-9._+-]", "_");
        return s.isEmpty() ? "unknown" : s.substring(0, Math.min(64, s.length()));
    }

    static long seconds(String retryAfter) {
        return retryAfter.matches("\\d{1,6}") ? Long.parseLong(retryAfter) : 0;
    }
}
