package mods.eln.bugreport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UploadTest {
    interface Answer {
        void to(HttpExchange x) throws IOException;
    }

    HttpServer server;
    volatile Answer answer;
    final AtomicInteger asked = new AtomicInteger();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", x -> {
            asked.incrementAndGet();
            answer.to(x);
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    Upload.Result send() {
        return Upload.send(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/report/eln"), new byte[]{1, 2, 3}, "26.3-0.2.0 (x)", "abc", Duration.ofSeconds(2));
    }

    void says(int status, String body) {
        answer = x -> {
            x.getRequestBody().readAllBytes();
            x.sendResponseHeaders(status, body.length());
            x.getResponseBody().write(body.getBytes());
            x.close();
        };
    }

    @Test
    void sendsTheZipAsAgreedAndReadsTheId() {
        String[] got = new String[5];
        answer = x -> {
            got[0] = x.getRequestMethod() + " " + x.getRequestURI();
            got[1] = x.getRequestHeaders().getFirst("Content-Type") + " " + x.getRequestHeaders().getFirst("Content-Length") + " " + x.getRequestHeaders().getFirst("Transfer-Encoding");
            got[2] = x.getRequestHeaders().getFirst("X-Report-Version");
            got[3] = x.getRequestHeaders().getFirst("X-Report-Commit");
            got[4] = java.util.Arrays.toString(x.getRequestBody().readAllBytes());
            x.sendResponseHeaders(201, 13);
            x.getResponseBody().write("ELN-7K3FQ2X9\n".getBytes());
            x.close();
        };
        assertEquals("ELN-7K3FQ2X9", send().id());
        assertArrayEquals(new String[]{"POST /v1/report/eln", "application/zip 3 null", "26.3-0.2.0__x_", "abc", "[1, 2, 3]"}, got);
    }

    @Test
    void anythingElseIsNoId() {
        for (String body : new String[]{"", "<b>hello</b>", "ELN-7K3FQ2X", "ELN-7K3FQ2X9 click http://x", "x".repeat(100_000)}) {
            says(201, body);
            Upload.Result r = send();
            assertNull(r.id(), body);
            assertEquals(201, r.status());
        }
        says(200, "ELN-7K3FQ2X9");
        assertNull(send().id());
    }

    @Test
    void refusalsKeepTheirStatusAndAreNotRetried() {
        answer = x -> {
            x.getRequestBody().readAllBytes();
            x.getResponseHeaders().add("Retry-After", "90");
            x.sendResponseHeaders(429, -1);
            x.close();
        };
        assertEquals(new Upload.Result(null, 429, 90), send());
        assertEquals(1, asked.get());
        answer = x -> {
            x.getResponseHeaders().add("Location", "/elsewhere");
            x.sendResponseHeaders(307, -1);
            x.close();
        };
        assertEquals(307, send().status());
        assertEquals(2, asked.get());
        assertEquals(0, Upload.seconds("Wed, 21 Oct 2026 07:28:00 GMT"));
    }

    @Test
    void anAnswerThatNeverComesOrNeverEndsIsGivenUp() {
        answer = x -> pause();
        assertTimeoutPreemptively(Duration.ofSeconds(8), () -> assertEquals(0, send().status()));
        assertEquals(1, asked.get());
        answer = x -> {
            x.sendResponseHeaders(201, 0);
            x.getResponseBody().write('E');
            x.getResponseBody().flush();
            pause();
        };
        assertTimeoutPreemptively(Duration.ofSeconds(8), () -> assertEquals(new Upload.Result(null, 201, 0), send()));
    }

    static void pause() {
        try {
            Thread.sleep(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void onlyHttpsOrThisMachine() {
        assertNotNull(Upload.address(BugReports.DEFAULT_URL));
        assertNotNull(Upload.address("http://localhost:8080/v1/report/eln"));
        for (String bad : new String[]{"", "http://bugs.example.org/", "ftp://x/", "https://user:pw@x/", "file:///etc/passwd", "not a url", "http://localhost.example.org/"})
            assertNull(Upload.address(bad), bad);
    }
}
