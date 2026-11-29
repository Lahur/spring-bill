package hr.bill.spring_bill.config.s3;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Configuration
@EnableConfigurationProperties(S3Properties.class)
public class S3Config {

    @Bean(destroyMethod = "close")
    public S3Client s3Client(S3Properties properties) {
        S3ClientBuilder builder = S3Client.builder().credentialsProvider(credentials(properties));
        if (properties.hasRegion()) {
            builder.region(Region.of(properties.region()));
        }
        if (properties.hasEndpointOverride()) {
            builder.endpointOverride(URI.create(properties.endpoint()))
                    .serviceConfiguration(pathStyle())
                    // Not every S3-compatible store supports the flexible checksums the SDK sends by default.
                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                    .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        }
        return builder.build();
    }

    /** Signs the URLs hub-bill downloads tenant assets from and uploads rendered PDFs to. */
    @Bean(destroyMethod = "close")
    public S3Presigner s3Presigner(S3Properties properties) {
        S3Presigner.Builder builder = S3Presigner.builder().credentialsProvider(credentials(properties));
        if (properties.hasRegion()) {
            builder.region(Region.of(properties.region()));
        }
        if (properties.hasEndpointOverride()) {
            builder.endpointOverride(URI.create(properties.endpoint()))
                    .serviceConfiguration(pathStyle());
        }
        return builder.build();
    }

    private static AwsCredentialsProvider credentials(S3Properties properties) {
        return properties.hasStaticCredentials()
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()))
                : DefaultCredentialsProvider.builder().build();
    }

    private static S3Configuration pathStyle() {
        return S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build();
    }
}
