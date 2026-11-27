package com.rayler.otp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * SMTP email sender, active only when {@code rayler.email.smtp.enabled=true}.
 * Requires {@code spring-boot-starter-mail} plus {@code spring.mail.*} properties.
 */
@Component
@ConditionalOnProperty(name = "rayler.email.smtp.enabled", havingValue = "true")
public final class SmtpEmailSender implements EmailSender {
    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private final JavaMailSender mailSender;
    private final String from;

    public SmtpEmailSender(JavaMailSender mailSender,
                           @Value("${rayler.email.smtp.from:Rayler <no-reply@rayler.local>}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Override
    public void send(String toEmail, String subject, String text) {
        if (toEmail == null || toEmail.isBlank()) throw new IllegalArgumentException("invalid_email");
        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(text, false);
            mailSender.send(message);
            log.info("EMAIL sent via SMTP to {}", toEmail);
        } catch (Exception e) {
            log.error("EMAIL send failed to {}: {}", toEmail, e.getMessage());
            throw new IllegalStateException("email_send_failed", e);
        }
    }
    @Override
    public void sendHtml(String toEmail, String subject, String html, String fallbackText) {
        if (toEmail == null || toEmail.isBlank()) throw new IllegalArgumentException("invalid_email");
        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(fallbackText == null ? "" : fallbackText, html == null ? "" : html);
            mailSender.send(message);
            log.info("HTML EMAIL sent via SMTP to {}", toEmail);
        } catch (Exception e) {
            log.error("HTML EMAIL send failed to {}: {}", toEmail, e.getMessage());
            throw new IllegalStateException("email_send_failed", e);
        }
    }

}
