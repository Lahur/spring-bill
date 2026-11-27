package hr.bill.spring_bill.service;

import hr.bill.spring_bill.config.r2.R2Properties;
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

/** Stores uploaded bill PDFs in the Cloudflare R2 bucket; entities keep the returned object key. */
@Slf4j
@Service
@RequiredArgsConstructor
public class R2StorageService {

    private final S3Client r2Client;

    private final S3Presigner r2Presigner;

    private final R2Properties r2Properties;

    public String upload(String key, MultipartFile file) {
        log.debug("Uploading {} ({} bytes) to R2 bucket {}", key, file.getSize(), r2Properties.bucket());
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(r2Properties.bucket())
                .key(key)
                .contentType(file.getContentType())
                .contentLength(file.getSize())
                .build();
        try {
            r2Client.putObject(request, RequestBody.fromInputStream(file.getInputStream(), file.getSize()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        log.debug("Uploaded {} to R2", key);
        return key;
    }

    public byte[] download(String key) {
        log.debug("Downloading {} from R2 bucket {}", key, r2Properties.bucket());
        byte[] content = r2Client.getObjectAsBytes(GetObjectRequest.builder()
                        .bucket(r2Properties.bucket())
                        .key(key)
                        .build())
                .asByteArray();
        log.debug("Downloaded {} ({} bytes) from R2", key, content.length);
        return content;
    }

    /** A URL anyone can GET {@code key} from until {@code ttl} runs out, without R2 credentials. */
    public String presignGet(String key, Duration ttl) {
        return r2Presigner.presignGetObject(request -> request
                        .signatureDuration(ttl)
                        .getObjectRequest(get -> get.bucket(r2Properties.bucket()).key(key)))
                .url()
                .toString();
    }
}
