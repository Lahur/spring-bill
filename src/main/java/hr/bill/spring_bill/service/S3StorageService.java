package hr.bill.spring_bill.service;

import hr.bill.spring_bill.config.s3.S3Properties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

/** Stores bill PDFs and hub assets in the S3 bucket; entities keep the returned object key. */
@Slf4j
@Service
@RequiredArgsConstructor
public class S3StorageService {

    private final S3Client s3Client;

    private final S3Presigner s3Presigner;

    private final S3Properties s3Properties;

    public String bucket() {
        return s3Properties.bucket();
    }

    public String upload(String key, MultipartFile file) {
        log.debug("Uploading {} ({} bytes) to S3 bucket {}", key, file.getSize(), s3Properties.bucket());
        try {
            s3Client.putObject(putRequest(key, file.getContentType(), file.getSize()),
                    RequestBody.fromInputStream(file.getInputStream(), file.getSize()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        log.debug("Uploaded {} to S3", key);
        return key;
    }

    public String upload(String key, byte[] content, String contentType) {
        log.debug("Uploading {} ({} bytes) to S3 bucket {}", key, content.length, s3Properties.bucket());
        s3Client.putObject(putRequest(key, contentType, content.length), RequestBody.fromBytes(content));
        return key;
    }

    public byte[] download(String key) {
        log.debug("Downloading {} from S3 bucket {}", key, s3Properties.bucket());
        byte[] content = s3Client.getObjectAsBytes(GetObjectRequest.builder()
                        .bucket(s3Properties.bucket())
                        .key(key)
                        .build())
                .asByteArray();
        log.debug("Downloaded {} ({} bytes) from S3", key, content.length);
        return content;
    }

    public void delete(String key) {
        log.debug("Deleting {} from S3 bucket {}", key, s3Properties.bucket());
        s3Client.deleteObject(request -> request.bucket(s3Properties.bucket()).key(key));
    }

    /** A URL anyone can GET {@code key} from until {@code ttl} runs out, without AWS credentials. */
    public String presignGet(String key, Duration ttl) {
        return s3Presigner.presignGetObject(request -> request
                        .signatureDuration(ttl)
                        .getObjectRequest(get -> get.bucket(s3Properties.bucket()).key(key)))
                .url()
                .toString();
    }

    /**
     * A URL anyone can PUT {@code key} to until {@code ttl} runs out, without AWS credentials.
     * The uploader must send exactly {@code contentType} as its Content-Type header.
     */
    public String presignPut(String key, Duration ttl, String contentType) {
        return s3Presigner.presignPutObject(request -> request
                        .signatureDuration(ttl)
                        .putObjectRequest(put -> put.bucket(s3Properties.bucket()).key(key).contentType(contentType)))
                .url()
                .toString();
    }

    private PutObjectRequest putRequest(String key, String contentType, long contentLength) {
        return PutObjectRequest.builder()
                .bucket(s3Properties.bucket())
                .key(key)
                .contentType(contentType)
                .contentLength(contentLength)
                .build();
    }
}
