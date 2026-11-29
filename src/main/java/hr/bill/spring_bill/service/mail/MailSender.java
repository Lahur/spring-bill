package hr.bill.spring_bill.service.mail;

import java.util.List;

/**
 * Hands a mail to mail-bill. Which transport is used depends on {@code bill.mail.transport}:
 * {@code http} (default; files inline, for local development and tests) or {@code sqs} (AWS).
 */
public interface MailSender {

    void send(String subject, String recipientEmail, List<MailAttachment> attachments);
}
