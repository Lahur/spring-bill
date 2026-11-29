package hr.bill.spring_bill.config.hub;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How spring-bill talks to hub-bill (the PDF renderer).
 * <ul>
 *   <li>{@code renderToStorage}: send hub-bill a presigned S3 PUT URL and read the PDF back from S3,
 *       instead of receiving it in the response body. Required when hub-bill runs on AWS Lambda,
 *       whose responses are capped at 6 MB.</li>
 *   <li>{@code signRequests}: SigV4-sign requests with the task role, for a Lambda Function URL
 *       using {@code AWS_IAM} auth.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "bill.hub")
public record HubProperties(
        boolean renderToStorage,
        boolean signRequests
) {}
