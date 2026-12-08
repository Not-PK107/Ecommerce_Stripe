package com.example.ecommerce;

import com.example.ecommerce.migration.ProductImageMigrationRunner;
import com.example.ecommerce.migration.StratusImageMigrationService;
import com.example.ecommerce.migration.StratusImageMigrationService.MigrationReport;
import com.example.ecommerce.migration.StratusImageMigrationService.MigrationStatus;
import com.example.ecommerce.migration.StratusImageMigrationService.StratusBucketGateway;
import com.example.ecommerce.service.CatalystDataStoreService;
import com.zc.component.object.ZCRowObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class ProductImageMigrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void migrationBeansAreDisabledByDefault() {
        assertEquals(0, applicationContext.getBeansOfType(ProductImageMigrationRunner.class).size());
        assertEquals(0, applicationContext.getBeansOfType(StratusImageMigrationService.class).size());
    }

    @Test
    void migratesValidExternalImageAndPersistsRollbackImmediately(@TempDir Path tempDir) throws Exception {
        CatalystDataStoreService dataStore = mock(CatalystDataStoreService.class);
        ZCRowObject row = row("89157000000053001", "Samsung S24 Ultra",
                "https://images.unsplash.com/photo-1610945265064-0e34e5519bbf?auto=format&fit=crop&w=800&q=80", null);
        when(dataStore.getAllRows("Product")).thenReturn(List.of(row));

        byte[] jpegBytes = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4};
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<InputStream> getResp = mockStreamResponse(200, "image/jpeg", jpegBytes);
        HttpResponse<Void> headResp = mockVoidResponse(200, "image/jpeg");

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    HttpRequest req = inv.getArgument(0);
                    return "HEAD".equalsIgnoreCase(req.method()) ? headResp : getResp;
                });

        StratusBucketGateway bucket = mock(StratusBucketGateway.class);
        when(bucket.putObject(anyString(), any(InputStream.class), eq("image/jpeg"))).thenReturn(true);
        when(bucket.headObject(anyString())).thenReturn(true);
        when(bucket.resolveObjectUrl(anyString()))
                .thenAnswer(inv -> "https://image-stripe-development.zohostratus.in/" + inv.getArgument(0));

        StratusImageMigrationService service = new StratusImageMigrationService(
                dataStore, httpClient, new ObjectMapper(), tempDir, Set.of("images.unsplash.com"));

        MigrationReport report = service.migrateAll(bucket);

        assertEquals(1, report.totalProducts());
        assertEquals(1, report.migratedCount());
        assertEquals(0, report.failedCount());
        assertEquals(MigrationStatus.MIGRATED, report.records().get(0).status());

        String key = report.records().get(0).prodImageKey();
        assertTrue(key.startsWith("products/89157000000053001/"));
        assertTrue(key.endsWith(".jpg"));

        InOrder order = inOrder(bucket, dataStore);
        order.verify(bucket).putObject(eq(key), any(InputStream.class), eq("image/jpeg"));
        order.verify(bucket).headObject(key);
        order.verify(bucket).resolveObjectUrl(key);
        order.verify(dataStore).updateRow(eq("Product"), eq("89157000000053001"), argThat(map ->
                ("https://image-stripe-development.zohostratus.in/" + key).equals(map.get("prodImage"))
                        && key.equals(map.get("prodImageKey"))));

        Path rollbackFile = Path.of(report.rollbackLogPath());
        assertTrue(Files.exists(rollbackFile));
        String jsonl = Files.readString(rollbackFile);
        assertTrue(jsonl.contains("images.unsplash.com/photo-1610945265064-0e34e5519bbf"));
        assertTrue(Files.exists(Path.of(report.summaryReportPath())));
    }

    @Test
    void doesNotUpdateDataStoreWhenPublicUrlVerificationFails(@TempDir Path tempDir) throws Exception {
        CatalystDataStoreService dataStore = mock(CatalystDataStoreService.class);
        ZCRowObject row = row("101", "Phone", "https://images.unsplash.com/photo-1.jpg", null);
        when(dataStore.getAllRows("Product")).thenReturn(List.of(row));

        byte[] pngBytes = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<InputStream> getResp = mockStreamResponse(200, "image/png", pngBytes);
        HttpResponse<Void> head403 = mockVoidResponse(403, "application/xml");

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> "HEAD".equalsIgnoreCase(((HttpRequest) inv.getArgument(0)).method()) ? head403 : getResp);

        StratusBucketGateway bucket = mock(StratusBucketGateway.class);
        when(bucket.putObject(anyString(), any(InputStream.class), eq("image/png"))).thenReturn(true);
        when(bucket.headObject(anyString())).thenReturn(true);
        when(bucket.resolveObjectUrl(anyString()))
                .thenAnswer(inv -> "https://image-stripe-development.zohostratus.in/" + inv.getArgument(0));

        StratusImageMigrationService service = new StratusImageMigrationService(
                dataStore, httpClient, new ObjectMapper(), tempDir, Set.of("images.unsplash.com"));

        MigrationReport report = service.migrateAll(bucket);

        assertEquals(1, report.failedCount());
        assertEquals(MigrationStatus.FAILED, report.records().get(0).status());
        verify(dataStore, never()).updateRow(anyString(), anyString(), anyMap());
    }

    @Test
    void rejectsUntrustedHostAndOversizedStreamAndInvalidMagicBytes(@TempDir Path tempDir) throws Exception {
        CatalystDataStoreService dataStore = mock(CatalystDataStoreService.class);
        ZCRowObject untrusted = row("1", "Untrusted", "https://evil.example.com/a.jpg", null);
        ZCRowObject oversized = row("2", "TooBig", "https://images.unsplash.com/big.jpg", null);
        ZCRowObject badMagic = row("3", "FakeImage", "https://images.unsplash.com/fake.jpg", null);
        when(dataStore.getAllRows("Product")).thenReturn(List.of(untrusted, oversized, badMagic));

        byte[] sixMb = new byte[(5 * 1024 * 1024) + 128];
        sixMb[0] = (byte) 0xFF;
        sixMb[1] = (byte) 0xD8;
        sixMb[2] = (byte) 0xFF;
        byte[] htmlBytes = "<html>not an image</html>".getBytes();

        HttpClient httpClient = mock(HttpClient.class);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    URI uri = ((HttpRequest) inv.getArgument(0)).uri();
                    if (uri.getPath().contains("big")) {
                        return mockStreamResponse(200, "image/jpeg", sixMb);
                    }
                    return mockStreamResponse(200, "image/jpeg", htmlBytes);
                });

        StratusBucketGateway bucket = mock(StratusBucketGateway.class);
        StratusImageMigrationService service = new StratusImageMigrationService(
                dataStore, httpClient, new ObjectMapper(), tempDir, Set.of("images.unsplash.com"));

        MigrationReport report = service.migrateAll(bucket);

        assertEquals(3, report.failedCount());
        verify(bucket, never()).putObject(anyString(), any(InputStream.class), anyString());
        verify(dataStore, never()).updateRow(anyString(), anyString(), anyMap());
    }

    @Test
    void skipsAlreadyMigratedAndHandlesStratusUrlsWithoutKeySafely(@TempDir Path tempDir) throws Exception {
        CatalystDataStoreService dataStore = mock(CatalystDataStoreService.class);
        ZCRowObject alreadyDone = row("10", "Done",
                "https://image-stripe-development.zohostratus.in/products/10/abc.webp", "products/10/abc.webp");
        ZCRowObject recoverable = row("11", "Recoverable",
                "https://image-stripe-development.zohostratus.in/products/11/xyz.webp", null);
        ZCRowObject unrecoverable = row("12", "Missing",
                "https://image-stripe-development.zohostratus.in/products/12/missing.webp", null);
        when(dataStore.getAllRows("Product")).thenReturn(List.of(alreadyDone, recoverable, unrecoverable));

        StratusBucketGateway bucket = mock(StratusBucketGateway.class);
        when(bucket.headObject("products/10/abc.webp")).thenReturn(true);
        when(bucket.headObject("products/11/xyz.webp")).thenReturn(true);
        when(bucket.headObject("products/12/missing.webp")).thenReturn(false);

        HttpClient httpClient = mock(HttpClient.class);
        StratusImageMigrationService service = new StratusImageMigrationService(
                dataStore, httpClient, new ObjectMapper(), tempDir, Set.of("images.unsplash.com"));

        MigrationReport report = service.migrateAll(bucket);

        assertEquals(1, report.skippedCount());
        assertEquals(1, report.recoveredKeyCount());
        assertEquals(1, report.manualReviewCount());
        verify(dataStore).updateRow("Product", "11", Map.of("prodImageKey", "products/11/xyz.webp"));
        verify(dataStore, times(1)).updateRow(anyString(), anyString(), anyMap());
        verifyNoInteractions(httpClient);
    }

    private static ZCRowObject row(String id, String name, String image, String key) {
        ZCRowObject row = ZCRowObject.getInstance();
        row.set("ROWID", id);
        row.set("prodName", name);
        if (image != null) row.set("prodImage", image);
        if (key != null) row.set("prodImageKey", key);
        return row;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<InputStream> mockStreamResponse(int status, String contentType, byte[] body) {
        HttpResponse<InputStream> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(status);
        when(resp.body()).thenReturn(new ByteArrayInputStream(body));
        when(resp.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of(contentType)), (k, v) -> true));
        return resp;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<Void> mockVoidResponse(int status, String contentType) {
        HttpResponse<Void> resp = mock(HttpResponse.class);
        when(resp.statusCode()).thenReturn(status);
        when(resp.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of(contentType)), (k, v) -> true));
        return resp;
    }
}
