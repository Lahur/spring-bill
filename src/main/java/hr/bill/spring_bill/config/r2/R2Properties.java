package hr.bill.spring_bill.config.r2;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cloudflare R2 (S3-compatible) connection settings. {@code endpoint} defaults to
 * {@code https://<accountId>.r2.cloudflarestorage.com}; set it explicitly to point at another
 * S3-compatible store (e.g. MinIO in integration tests), in which case {@code accountId} is unused.
 */
@ConfigurationProperties(prefix = "bill.r2")
public record R2Properties(
        String accountId,
        String accessKey,
        String secretKey,
        String bucket,
        String endpoint,
        String region
) {

    public String resolvedEndpoint() {
        return endpoint != null && !endpoint.isBlank()
                ? endpoint
                : "https://" + accountId + ".r2.cloudflarestorage.com";
    }

    public String resolvedRegion() {
        return region != null && !region.isBlank() ? region : "auto";
    }
}
