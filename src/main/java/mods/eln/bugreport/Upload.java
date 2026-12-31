package mods.eln.bugreport;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Sends a report to the bug report service (bugcatcher, format v1): one POST of the zip, answered with the report's ID.
 * No redirect is followed and nothing is tried twice. Of an answer only the status, a sane Retry-After and an ID of the
 * right form are used. Stasis's F7 report is sent with it too.
 */
public final class Upload {
    private Upload() {
    }

    private static final Pattern ID = Pattern.compile("[A-Z]{2,8}-[2-9A-HJKMNP-Z]{8}");

    /** The ID the report got, or why there is none: the HTTP status (0: no answer) and how long to wait (s; 0: unknown). */
    public record Result(String id, int status, long retryAfter) {
    }

    /** The service's address, if it is one a report may be sent to: https, or this machine (tests). */
    public static URI address(String url) {
        try {
            URI u = new URI(url.trim());
            if (u.getHost() == null || u.getUserInfo() != null) return null;
            boolean here = u.getHost().equals("localhost") || u.getHost().equals("127.0.0.1");
            return "https".equals(u.getScheme()) || here && "http".equals(u.getScheme()) ? u : null;
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    /** Blocks until the service has answered in full or the time is up (off the server thread). */
    public static Result send(URI to, byte[] zip, String version, String commit, Duration timeout) {
        HttpRequest q = HttpRequest.newBuilder(to).timeout(timeout).version(HttpClient.Version.HTTP_1_1)
            .header("Content-Type", "application/zip")
            .header("X-Report-Version", headerText(version)).header("X-Report-Commit", headerText(commit))
            .POST(HttpRequest.BodyPublishers.ofByteArray(zip)).build();
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(15)).build();
        // (the status counts even if the rest of the answer is cut off, endless or too long)
        AtomicReference<HttpResponse.ResponseInfo> head = new AtomicReference<>();
        String body = "";
        try {
            body = client.sendAsync(q, info -> {
                head.set(info);
                return info.statusCode() == 201 ? HttpResponse.BodySubscribers.limiting(HttpResponse.BodySubscribers.ofString(StandardCharsets.US_ASCII), 64)
                    : HttpResponse.BodySubscribers.replacing("");
            }).get(timeout.toMillis(), TimeUnit.MILLISECONDS).body().trim();
        } catch (ExecutionException | TimeoutException e) {
            mods.eln.Eln.LOG.warn("bug report upload: no whole answer: {}", String.valueOf(e.getCause() == null ? e : e.getCause()));   // (judged by what came, below)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            client.shutdownNow();
        }
        if (head.get() == null) return new Result(null, 0, 0);
        int status = head.get().statusCode();
        if (status == 201 && ID.matcher(body).matches()) return new Result(body, status, 0);
        return new Result(null, status, seconds(head.get().headers().firstValue("Retry-After").orElse("")));
    }

    static String headerText(String s) {
        s = s.replaceAll("[^A-Za-z0-9._+-]", "_");
        return s.isEmpty() ? "unknown" : s.substring(0, Math.min(64, s.length()));
    }

    static long seconds(String retryAfter) {
        return retryAfter.matches("\\d{1,6}") ? Long.parseLong(retryAfter) : 0;
    }
}
