package hr.bill.spring_bill.service.mail;

import hr.bill.spring_bill.clients.mail_bill.MailBillClient;
import hr.bill.spring_bill.dto.mail_bill.request.MailFile;
import hr.bill.spring_bill.dto.mail_bill.request.SendMailRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.List;

/** Posts the mail, attachments base64-inlined, to mail-bill's HTTP endpoint. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "bill.mail.transport", havingValue = "http", matchIfMissing = true)
public class HttpMailSender implements MailSender {

    private final MailBillClient mailBillClient;

    @Override
    public void send(String subject, String recipientEmail, List<MailAttachment> attachments) {
        mailBillClient.sendMail(SendMailRequest.builder()
                .subject(subject)
                .recipientEmail(recipientEmail)
                .files(attachments.stream()
                        .map(a -> MailFile.builder()
                                .fileName(a.fileName())
                                .fileContent(Base64.getEncoder().encodeToString(a.content()))
                                .build())
                        .toList())
                .build());
    }
}
