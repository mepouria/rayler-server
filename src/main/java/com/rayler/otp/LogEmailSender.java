package com.rayler.otp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Default email sender: logs the message (including the OTP code) so the flow is
 * fully testable without an SMTP server. Configure {@code rayler.email.smtp.enabled=true}
 * plus spring.mail.* properties to switch to real SMTP delivery.
 */
@Component
@ConditionalOnMissingBean(SmtpEmailSender.class)
public final class LogEmailSender implements EmailSender {
    private static final Logger log = LoggerFactory.getLogger(LogEmailSender.class);

    @Value("${rayler.otp.expose-debug-code:false}") private boolean exposeDebugCode;

    @Override
    public void send(String toEmail, String subject, String text) {
        if (toEmail == null || toEmail.isBlank()) throw new IllegalArgumentException("invalid_email");
        if (exposeDebugCode) {
            log.warn("EMAIL debug delivery -> to={} subject={} body={}", toEmail, subject, text);
        } else {
            // Never leak OTPs into production logs. This sender is a development fallback only.
            log.warn("EMAIL delivery is not configured; message not sent (to={}, subject={})", toEmail, subject);
        }
    }
}
