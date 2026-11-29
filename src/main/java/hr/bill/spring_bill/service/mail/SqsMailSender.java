package hr.bill.spring_bill.service.mail;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import hr.bill.spring_bill.service.S3StorageService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Uploads the attachments to S3 under {@code tmp/mail/<uuid>/} and enqueues an SQS message with their
 * keys; the mail-bill Lambda consumes it, sends through SES and deletes the attachments. They go by
 * key, not inline, because SQS messages are capped at 256 KB. The bucket's {@code tmp/} lifecycle rule
 * expires anything left behind (e.g. mails that ended up in the dead-letter queue).
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "bill.mail.transport", havingValue = "sqs")
public class SqsMailSender implements MailSender {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final S3StorageService s3StorageService;

    private final String queueUrl;

    private final SqsClient sqsClient = SqsClient.create();

    public SqsMailSender(S3StorageService s3StorageService, @Value("${bill.mail.queue-url}") String queueUrl) {
        this.s3StorageService = s3StorageService;
        this.queueUrl = queueUrl;
    }

    @Override
    public void send(String subject, String recipientEmail, List<MailAttachment> attachments) {
        String prefix = "tmp/mail/" + UUID.randomUUID() + "/";
        List<MailFileRef> files = new ArrayList<>();
        for (int i = 0; i < attachments.size(); i++) {
            MailAttachment attachment = attachments.get(i);
            String key = prefix + (i + 1);
            s3StorageService.upload(key, attachment.content(), "application/octet-stream");
            files.add(new MailFileRef(attachment.fileName(), key));
        }

        String body;
        try {
            body = JSON.writeValueAsString(new MailMessage(subject, recipientEmail, s3StorageService.bucket(), files));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        String messageId = sqsClient.sendMessage(r -> r.queueUrl(queueUrl).messageBody(body)).messageId();
        log.info("Queued mail to {} with {} attachment(s) as SQS message {}", recipientEmail, files.size(), messageId);
    }

    @PreDestroy
    void close() {
        sqsClient.close();
    }

    record MailMessage(
            String subject,
            @JsonProperty("recipient_email") String recipientEmail,
            String bucket,
            List<MailFileRef> files
    ) {}

    record MailFileRef(
            @JsonProperty("file_name") String fileName,
            @JsonProperty("s3_key") String s3Key
    ) {}
}
