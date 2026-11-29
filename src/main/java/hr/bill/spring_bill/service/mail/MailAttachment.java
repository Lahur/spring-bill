package hr.bill.spring_bill.service.mail;

/** One mail attachment; {@code fileName} has no extension (mail-bill derives it from the content). */
public record MailAttachment(String fileName, byte[] content) {}
