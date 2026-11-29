package hr.bill.spring_bill.clients.bill_pdf;

import feign.RequestInterceptor;
import hr.bill.spring_bill.config.hub.HubProperties;
import org.springframework.context.annotation.Bean;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;
import software.amazon.awssdk.regions.providers.DefaultAwsRegionProviderChain;

import java.net.URI;
import java.util.List;
import java.util.Map;

/** Feign config for {@link BillPdfClient}; not a @Configuration, so it only applies to that client. */
public class HubBillClientConfig {

    /**
     * SigV4-signs every request for a Lambda Function URL with {@code AWS_IAM} auth (service
     * {@code lambda}), using the default credentials chain (the ECS task role) and region.
     */
    @Bean
    public RequestInterceptor hubBillSigningInterceptor(HubProperties hubProperties) {
        if (!hubProperties.signRequests()) {
            return template -> { };
        }
        AwsCredentialsProvider credentials = DefaultCredentialsProvider.builder().build();
        String region = new DefaultAwsRegionProviderChain().getRegion().id();
        AwsV4HttpSigner signer = AwsV4HttpSigner.create();

        return template -> {
            SdkHttpRequest request = SdkHttpRequest.builder()
                    .method(SdkHttpMethod.fromValue(template.method()))
                    .uri(URI.create(template.feignTarget().url() + template.url()))
                    .build();
            byte[] body = template.body();
            var signed = signer.sign(r -> r
                    .identity(credentials.resolveIdentity().join())
                    .request(request)
                    .payload(body == null ? null : ContentStreamProvider.fromByteArray(body))
                    .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, "lambda")
                    .putProperty(AwsV4HttpSigner.REGION_NAME, region));
            for (Map.Entry<String, List<String>> header : signed.request().headers().entrySet()) {
                // Feign derives Host from the URL itself.
                if (!header.getKey().equalsIgnoreCase("Host")) {
                    template.header(header.getKey(), header.getValue());
                }
            }
        };
    }
}
