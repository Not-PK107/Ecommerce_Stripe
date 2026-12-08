package com.example.ecommerce.migration;

import com.zc.common.ZCProject;
import com.zc.component.stratus.ZCBucket;
import com.zc.component.stratus.ZCObject;
import com.zc.component.stratus.ZCStratus;
import com.zc.component.stratus.beans.ZCPutObjectOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * Standalone one-time migration runner for moving external product images into Catalyst Stratus.
 * Disabled by default; only runs when {@code --app.migration.stratus-images.enabled=true} is passed.
 */
@Component
@ConditionalOnProperty(name = "app.migration.stratus-images.enabled", havingValue = "true")
public class ProductImageMigrationRunner implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(ProductImageMigrationRunner.class);

    private final StratusImageMigrationService migrationService;
    private final ObjectProvider<ZCProject> zcProjectProvider;
    private final ConfigurableApplicationContext applicationContext;
    private final String bucketName;

    public ProductImageMigrationRunner(
            StratusImageMigrationService migrationService,
            ObjectProvider<ZCProject> zcProjectProvider,
            ConfigurableApplicationContext applicationContext,
            @Value("${zoho.catalyst.stratus.bucket:image-stripe}") String bucketName) {
        this.migrationService = migrationService;
        this.zcProjectProvider = zcProjectProvider;
        this.applicationContext = applicationContext;
        this.bucketName = bucketName;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        ZCProject project = zcProjectProvider.getIfAvailable();
        ZCStratus stratus = project != null ? ZCStratus.getInstance(project) : ZCStratus.getInstance();

        if (!Boolean.TRUE.equals(stratus.headBucket(bucketName))) {
            throw new IllegalStateException("Catalyst Stratus bucket '" + bucketName + "' does not exist or is inaccessible");
        }

        ZCBucket bucket = stratus.bucketInstance(bucketName);
        StratusImageMigrationService.StratusBucketGateway gateway = new SdkStratusBucketGateway(bucket);
        StratusImageMigrationService.MigrationReport report = migrationService.migrateAll(gateway);

        logger.info("Stratus image migration complete: total={}, migrated={}, skipped={}, recoveredKey={}, manualReview={}, failed={}, rollbackLog={}, summary={}",
                report.totalProducts(),
                report.migratedCount(),
                report.skippedCount(),
                report.recoveredKeyCount(),
                report.manualReviewCount(),
                report.failedCount(),
                report.rollbackLogPath(),
                report.summaryReportPath());

        int exitCode = report.failedCount() > 0 ? 1 : 0;
        SpringApplication.exit(applicationContext, () -> exitCode);
    }

    private static final class SdkStratusBucketGateway implements StratusImageMigrationService.StratusBucketGateway {

        private final ZCBucket bucket;

        private SdkStratusBucketGateway(ZCBucket bucket) {
            this.bucket = bucket;
        }

        @Override
        public boolean headObject(String key) throws Exception {
            return Boolean.TRUE.equals(bucket.headObject(key));
        }

        @Override
        public boolean putObject(String key, InputStream stream, String contentType) throws Exception {
            ZCPutObjectOptions options = ZCPutObjectOptions.getInstance();
            options.setContentType(contentType);
            options.setOverwrite(Boolean.FALSE);
            return Boolean.TRUE.equals(bucket.putObject(key, stream, options));
        }

        @Override
        public String resolveObjectUrl(String key) throws Exception {
            ZCObject details = bucket.getObjectInstance(key).getDetails();
            if (details != null && details.getObjectUrl() != null && !details.getObjectUrl().isBlank()) {
                return details.getObjectUrl();
            }
            if (details != null && details.getCachedUrl() != null && !details.getCachedUrl().isBlank()) {
                return details.getCachedUrl();
            }
            throw new IllegalStateException("Stratus did not return an objectUrl for uploaded key: " + key);
        }
    }
}
