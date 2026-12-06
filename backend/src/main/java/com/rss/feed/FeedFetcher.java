package com.rss.feed;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Downloads feeds and web pages with a size limit, validated redirects and one overall deadline.
 * The JDK client's request timeout only covers waiting for the response headers, so the body read
 * is bounded separately; otherwise a server that stalls mid-body would block the caller forever.
 */
@Component
public class FeedFetcher {

    private static final int MAX_REDIRECTS = 5;

    private final HttpClient httpClient;
    private final String userAgent;
    private final Duration timeout;
    private final Duration totalTimeout;
    private final int maxBytes;
    private final ExecutorService bodyReaders = Executors.newVirtualThreadPerTaskExecutor();

    public FeedFetcher(@Value("${rss.fetch.timeout-seconds:10}") int timeoutSeconds,
                       @Value("${rss.fetch.total-timeout-seconds:20}") int totalTimeoutSeconds,
                       @Value("${rss.fetch.max-bytes:5242880}") int maxBytes,
                       @Value("${rss.site.base-url:}") String siteBaseUrl) {
        String base = siteBaseUrl == null ? "" : siteBaseUrl.trim().replaceAll("/+$", "");
        this.userAgent = base.isEmpty()
                ? "Mozilla/5.0 (compatible; RssReader/1.0)"
                : "Mozilla/5.0 (compatible; RssReader/1.0; +" + base + ")";
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.totalTimeout = Duration.ofSeconds(totalTimeoutSeconds);
        this.maxBytes = maxBytes;
        // Redirects are followed manually so every hop goes through UrlGuard.
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .sslContext(TrustStores.sslContext())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public record FetchResult(URI finalUri, String contentType, byte[] body) {
    }

    public FetchResult fetch(String url) {
        URI current = UrlGuard.validate(url);
        long deadline = System.nanoTime() + totalTimeout.toNanos();
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (hop > 0) {
                    UrlGuard.validate(current.toString());
                }
                HttpRequest request = HttpRequest.newBuilder(current)
                        .timeout(timeout)
                        .header("User-Agent", userAgent)
                        .header("Accept", "application/rss+xml, application/atom+xml, application/feed+json, "
                                + "application/xml;q=0.9, text/xml;q=0.9, text/html;q=0.8, */*;q=0.5")
                        .GET()
                        .build();

                CompletableFuture<HttpResponse<InputStream>> pending =
                        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
                HttpResponse<InputStream> response = await(pending, deadline, () -> pending.cancel(true));
                int status = response.statusCode();
                InputStream body = response.body();
                try (body) {
                    if (status >= 300 && status < 400) {
                        String location = response.headers().firstValue("Location")
                                .orElseThrow(() -> new FeedException("Redirect without Location header"));
                        current = current.resolve(location.trim());
                        continue;
                    }
                    if (status != 200) {
                        throw new FeedException("Could not load URL (HTTP " + status + ")");
                    }
                    CompletableFuture<byte[]> read = CompletableFuture.supplyAsync(() -> {
                        try {
                            return body.readNBytes(maxBytes + 1);
                        } catch (IOException e) {
                            throw new FeedException("Could not load URL: " + e.getMessage(), e);
                        }
                    }, bodyReaders);
                    // Closing the stream aborts the exchange and unblocks the reader thread.
                    byte[] bytes = await(read, deadline, () -> closeQuietly(body));
                    if (bytes.length > maxBytes) {
                        throw new FeedException("Response is larger than " + maxBytes + " bytes");
                    }
                    String contentType = response.headers().firstValue("Content-Type").orElse("");
                    return new FetchResult(current, contentType, bytes);
                }
            }
            throw new FeedException("Too many redirects");
        } catch (IOException e) {
            throw new FeedException("Could not load URL: " + e.getMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new FeedException("Invalid redirect URL", e);
        }
    }

    /** Waits for the future until the deadline; on timeout runs {@code onTimeout} and throws. */
    private static <T> T await(CompletableFuture<T> future, long deadline, Runnable onTimeout) {
        long remaining = deadline - System.nanoTime();
        try {
            if (remaining <= 0) throw new TimeoutException();
            return future.get(remaining, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            onTimeout.run();
            throw new FeedException("Timed out loading URL", e);
        } catch (InterruptedException e) {
            onTimeout.run();
            Thread.currentThread().interrupt();
            throw new FeedException("Interrupted while loading URL", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof FeedException fe) throw fe;
            if (cause instanceof java.net.http.HttpTimeoutException) {
                throw new FeedException("Timed out loading URL", cause);
            }
            throw new FeedException("Could not load URL: " + cause.getMessage(), cause);
        }
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // already failing
        }
    }
}
