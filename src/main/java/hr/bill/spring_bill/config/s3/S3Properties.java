package hr.bill.spring_bill.config.s3;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Amazon S3 settings for the bucket that holds bill PDFs, tenant hub assets and transient
 * render/mail files.
 * <ul>
 *   <li>{@code region}: blank means the SDK's default chain ({@code AWS_REGION}, which ECS sets).</li>
 *   <li>{@code accessKey}/{@code secretKey}: blank means the SDK's default credentials chain
 *       (the ECS task role in production); set them only for local stores.</li>
 *   <li>{@code endpoint}: blank means real S3; set it to point at another S3-compatible store
 *       (e.g. S3Mock/MinIO in tests or local development), which switches to path-style access.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "bill.s3")
public record S3Properties(
        String bucket,
        String region,
        String accessKey,
        String secretKey,
        String endpoint
) {

    public boolean hasEndpointOverride() {
        return endpoint != null && !endpoint.isBlank();
    }

    public boolean hasStaticCredentials() {
        return accessKey != null && !accessKey.isBlank();
    }

    public boolean hasRegion() {
        return region != null && !region.isBlank();
    }
}
