package com.example.ecommerce.migration;

import com.example.ecommerce.service.CatalystDataStoreService;
import com.zc.component.object.ZCRowObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Resumable, single-record-streaming migration service that downloads external product images
 * from trusted HTTPS hosts, validates content, uploads to Zoho Catalyst Stratus, verifies
 * unauthenticated public accessibility, and updates Catalyst DataStore.
 */
@Service
@ConditionalOnProperty(name = "app.migration.stratus-images.enabled", havingValue = "true")
public class StratusImageMigrationService {

    private static final Logger logger = LoggerFactory.getLogger(StratusImageMigrationService.class);
    static final long MAX_IMAGE_BYTES = 5L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 3;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final DateTimeFormatter REPORT_TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/jpg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/avif", "avif"
    );

    private final CatalystDataStoreService dataStore;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Path reportDir;
    private final Set<String> trustedHosts;

    @Autowired
    public StratusImageMigrationService(
            CatalystDataStoreService dataStore,
            @Value("${app.migration.stratus-images.report-dir:migration-reports}") String reportDir,
            @Value("${app.migration.stratus-images.trusted-hosts:images.unsplash.com,plus.unsplash.com}") String trustedHosts) {
        this(
                dataStore,
                HttpClient.newBuilder()
                        .connectTimeout(CONNECT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                new ObjectMapper(),
                Path.of(reportDir),
                parseTrustedHosts(trustedHosts)
        );
    }

    public StratusImageMigrationService(
            CatalystDataStoreService dataStore,
            HttpClient httpClient,
            ObjectMapper objectMapper,
            Path reportDir,
            Set<String> trustedHosts) {
        this.dataStore = dataStore;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.reportDir = reportDir;
        this.trustedHosts = trustedHosts;
    }

    public MigrationReport migrateAll(StratusBucketGateway bucket) throws IOException {
        Files.createDirectories(reportDir);
        String runId = REPORT_TS_FORMAT.format(Instant.now());
        Path jsonlPath = reportDir.resolve("product-image-migration-" + runId + ".jsonl");
        Path summaryPath = reportDir.resolve("product-image-migration-" + runId + "-summary.json");

        List<ZCRowObject> rows = dataStore.getAllRows("Product");
        List<MigrationRecord> records = new ArrayList<>();

        try (BufferedWriter writer = Files.newBufferedWriter(
                jsonlPath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {

            for (ZCRowObject row : rows) {
                MigrationRecord record = processRow(row, bucket);
                records.add(record);
                writer.write(objectMapper.writeValueAsString(record));
                writer.newLine();
                writer.flush();
            }
        }

        MigrationReport report = buildReport(records, jsonlPath, summaryPath);
        Files.writeString(summaryPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report),
                StandardCharsets.UTF_8);
        return report;
    }

    private MigrationRecord processRow(ZCRowObject row, StratusBucketGateway bucket) {
        String productId = CatalystDataStoreService.getString(row, "ROWID");
        String prodName = CatalystDataStoreService.getString(row, "prodName");
        String originalUrl = CatalystDataStoreService.getString(row, "prodImage");
        String existingKey = CatalystDataStoreService.getString(row, "prodImageKey");

        if (productId == null || productId.isBlank()) {
            return MigrationRecord.failed(null, prodName, originalUrl, existingKey, "Missing ROWID");
        }

        try {
            if (existingKey != null && !existingKey.isBlank()) {
                if (bucket.headObject(existingKey)) {
                    return MigrationRecord.skipped(productId, prodName, originalUrl, existingKey,
                            "Already migrated and verified in Stratus");
                }
                if (isStratusUrl(originalUrl)) {
                    return MigrationRecord.manualReview(productId, prodName, originalUrl, existingKey,
                            "prodImageKey points to missing Stratus object");
                }
            }

            if (originalUrl == null || originalUrl.isBlank()) {
                return MigrationRecord.skipped(productId, prodName, originalUrl, existingKey,
                        "No prodImage URL present");
            }

            if (isStratusUrl(originalUrl)) {
                return handleExistingStratusUrlWithoutKey(productId, prodName, originalUrl, bucket);
            }

            return migrateExternalImage(productId, prodName, originalUrl.trim(), bucket);
        } catch (Exception ex) {
            logger.error("Failed migrating productId={} ({}): {}", productId, prodName, ex.getMessage(), ex);
            return MigrationRecord.failed(productId, prodName, originalUrl, existingKey, ex.getMessage());
        }
    }

    private MigrationRecord handleExistingStratusUrlWithoutKey(
            String productId, String prodName, String originalUrl, StratusBucketGateway bucket) throws Exception {
        String recoveredKey = extractStratusObjectKey(originalUrl);
        if (recoveredKey != null && bucket.headObject(recoveredKey)) {
            dataStore.updateRow("Product", productId, Map.of("prodImageKey", recoveredKey));
            return new MigrationRecord(productId, prodName, originalUrl, originalUrl, recoveredKey,
                    MigrationStatus.RECOVERED_KEY, "Recovered missing prodImageKey from existing Stratus URL",
                    Instant.now().toString());
        }
        return MigrationRecord.manualReview(productId, prodName, originalUrl, null,
                "Existing Stratus URL without verifiable prodImageKey");
    }

    private MigrationRecord migrateExternalImage(
            String productId, String prodName, String originalUrl, StratusBucketGateway bucket) throws Exception {
        Path tempFile = Files.createTempFile("stratus-mig-" + productId + "-", ".img");
        try {
            DownloadedImage downloaded = downloadAndValidate(originalUrl, tempFile);
            String objectKey = "products/" + productId + "/" + UUID.randomUUID() + "." + downloaded.extension();

            try (InputStream fileStream = Files.newInputStream(tempFile)) {
                boolean uploaded = bucket.putObject(objectKey, fileStream, downloaded.contentType());
                if (!uploaded) {
                    throw new IllegalStateException("Stratus putObject returned false for key " + objectKey);
                }
            }

            if (!bucket.headObject(objectKey)) {
                throw new IllegalStateException("Stratus headObject verification failed for key " + objectKey);
            }

            String publicUrl = bucket.resolveObjectUrl(objectKey);
            verifyPublicAccess(publicUrl);

            Map<String, Object> updates = new LinkedHashMap<>();
            updates.put("prodImage", publicUrl);
            updates.put("prodImageKey", objectKey);
            dataStore.updateRow("Product", productId, updates);

            return new MigrationRecord(productId, prodName, originalUrl, publicUrl, objectKey,
                    MigrationStatus.MIGRATED, null, Instant.now().toString());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    DownloadedImage downloadAndValidate(String urlString, Path destination) throws IOException, InterruptedException {
        URI currentUri = validateTrustedHttpsUri(urlString);
        HttpResponse<InputStream> response = null;

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpRequest request = HttpRequest.newBuilder(currentUri)
                    .timeout(REQUEST_TIMEOUT)
                    .GET()
                    .build();
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                try (InputStream ignored = response.body()) {
                    String location = response.headers().firstValue("Location")
                            .orElseThrow(() -> new IllegalStateException("Redirect missing Location header"));
                    URI nextUri = currentUri.resolve(location);
                    currentUri = validateTrustedHttpsUri(nextUri.toString());
                }
                continue;
            }
            if (status != 200) {
                try (InputStream ignored = response.body()) {
                    throw new IllegalStateException("External image returned HTTP " + status);
                }
            }
            break;
        }

        if (response == null || response.statusCode() != 200) {
            throw new IllegalStateException("Too many redirects downloading image");
        }

        String contentType = normalizeContentType(response.headers().firstValue("Content-Type").orElse(""));
        String expectedExt = ALLOWED_CONTENT_TYPES.get(contentType);
        if (expectedExt == null) {
            try (InputStream ignored = response.body()) {
                throw new IllegalStateException("Disallowed image Content-Type: " + contentType);
            }
        }

        response.headers().firstValueAsLong("Content-Length").ifPresent(len -> {
            if (len > MAX_IMAGE_BYTES) {
                throw new IllegalStateException("Image exceeds 5 MB limit (" + len + " bytes)");
            }
        });

        byte[] headerBytes = new byte[16];
        int headerRead = 0;
        long totalBytes = 0;

        try (InputStream in = response.body();
             OutputStream out = Files.newOutputStream(destination, StandardOpenOption.TRUNCATE_EXISTING)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                totalBytes += n;
                if (totalBytes > MAX_IMAGE_BYTES) {
                    throw new IllegalStateException("Image stream exceeded 5 MB limit");
                }
                if (headerRead < headerBytes.length) {
                    int copyLen = Math.min(n, headerBytes.length - headerRead);
                    System.arraycopy(buffer, 0, headerBytes, headerRead, copyLen);
                    headerRead += copyLen;
                }
                out.write(buffer, 0, n);
            }
        }

        if (totalBytes == 0 || !matchesImageMagicBytes(headerBytes, headerRead, expectedExt)) {
            throw new IllegalStateException("Downloaded content failed magic-byte validation for " + contentType);
        }

        return new DownloadedImage(contentType, expectedExt, totalBytes);
    }

    void verifyPublicAccess(String publicUrl) throws IOException, InterruptedException {
        URI uri = validateHttpsUrlOnly(publicUrl);
        HttpRequest headReq = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<Void> headRes = httpClient.send(headReq, HttpResponse.BodyHandlers.discarding());
        int status = headRes.statusCode();

        if (status == 405 || status == 501) {
            HttpRequest rangeReq = HttpRequest.newBuilder(uri)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Range", "bytes=0-0")
                    .GET()
                    .build();
            HttpResponse<Void> rangeRes = httpClient.send(rangeReq, HttpResponse.BodyHandlers.discarding());
            status = rangeRes.statusCode();
            headRes = rangeRes;
        }

        if (status != 200 && status != 206) {
            throw new IllegalStateException("Public Stratus URL check failed with HTTP " + status + " for " + publicUrl);
        }

        String ct = normalizeContentType(headRes.headers().firstValue("Content-Type").orElse(""));
        if (!ct.startsWith("image/")) {
            throw new IllegalStateException("Public Stratus URL returned non-image Content-Type: " + ct);
        }
    }

    URI validateTrustedHttpsUri(String rawUrl) {
        URI uri = validateHttpsUrlOnly(rawUrl);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!trustedHosts.contains(host)) {
            throw new IllegalArgumentException("Untrusted external image host: " + host);
        }
        try {
            for (InetAddress addr : InetAddress.getAllByName(host)) {
                if (addr.isAnyLocalAddress() || addr.isLoopbackAddress()
                        || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) {
                    throw new IllegalArgumentException("Host resolves to restricted IP address: " + host);
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed DNS resolution for host: " + host, ex);
        }
        return uri;
    }

    private URI validateHttpsUrlOnly(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL is blank");
        }
        URI uri = URI.create(rawUrl.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("Only HTTPS URLs are allowed: " + rawUrl);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("URL missing host: " + rawUrl);
        }
        return uri;
    }

    static boolean isStratusUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host != null && host.toLowerCase(Locale.ROOT).contains("zohostratus.");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    static String extractStratusObjectKey(String url) {
        try {
            String rawPath = URI.create(url.trim()).getRawPath();
            if (rawPath == null || rawPath.isBlank()) {
                return null;
            }
            String trimmed = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
            if (trimmed.startsWith("_signed/")) {
                trimmed = trimmed.substring("_signed/".length());
            }
            String decoded = URLDecoder.decode(trimmed, StandardCharsets.UTF_8);
            return decoded.isBlank() ? null : decoded;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static boolean matchesImageMagicBytes(byte[] bytes, int len, String ext) {
        if (len < 4) {
            return false;
        }
        return switch (ext) {
            case "jpg" -> (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "png" -> (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            case "webp" -> len >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            case "avif" -> len >= 12
                    && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p'
                    && bytes[8] == 'a' && bytes[9] == 'v' && bytes[10] == 'i'
                    && (bytes[11] == 'f' || bytes[11] == 's');
            default -> false;
        };
    }

    private static String normalizeContentType(String raw) {
        int semi = raw.indexOf(';');
        String base = semi >= 0 ? raw.substring(0, semi) : raw;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private static Set<String> parseTrustedHosts(String rawHosts) {
        if (rawHosts == null || rawHosts.isBlank()) {
            return Set.of();
        }
        return Set.of(rawHosts.split(",")).stream()
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    private MigrationReport buildReport(List<MigrationRecord> records, Path jsonlPath, Path summaryPath) {
        int migrated = 0, skipped = 0, recovered = 0, manualReview = 0, failed = 0;
        for (MigrationRecord r : records) {
            switch (r.status()) {
                case MIGRATED -> migrated++;
                case SKIPPED -> skipped++;
                case RECOVERED_KEY -> recovered++;
                case MANUAL_REVIEW -> manualReview++;
                case FAILED -> failed++;
            }
        }
        return new MigrationReport(
                records.size(), migrated, skipped, recovered, manualReview, failed,
                jsonlPath.toAbsolutePath().toString(),
                summaryPath.toAbsolutePath().toString(),
                records
        );
    }

    public interface StratusBucketGateway {
        boolean headObject(String key) throws Exception;
        boolean putObject(String key, InputStream stream, String contentType) throws Exception;
        String resolveObjectUrl(String key) throws Exception;
    }

    public enum MigrationStatus {
        MIGRATED,
        SKIPPED,
        RECOVERED_KEY,
        MANUAL_REVIEW,
        FAILED
    }

    public record DownloadedImage(String contentType, String extension, long sizeBytes) {}

    public record MigrationRecord(
            String productId,
            String prodName,
            String originalUrl,
            String newStratusUrl,
            String prodImageKey,
            MigrationStatus status,
            String message,
            String timestamp
    ) {
        static MigrationRecord skipped(String id, String name, String origUrl, String key, String msg) {
            return new MigrationRecord(id, name, origUrl, origUrl, key, MigrationStatus.SKIPPED, msg,
                    Instant.now().toString());
        }

        static MigrationRecord manualReview(String id, String name, String origUrl, String key, String msg) {
            return new MigrationRecord(id, name, origUrl, null, key, MigrationStatus.MANUAL_REVIEW, msg,
                    Instant.now().toString());
        }

        static MigrationRecord failed(String id, String name, String origUrl, String key, String msg) {
            return new MigrationRecord(id, name, origUrl, null, key, MigrationStatus.FAILED, msg,
                    Instant.now().toString());
        }
    }

    public record MigrationReport(
            int totalProducts,
            int migratedCount,
            int skippedCount,
            int recoveredKeyCount,
            int manualReviewCount,
            int failedCount,
            String rollbackLogPath,
            String summaryReportPath,
            List<MigrationRecord> records
    ) {}
}
