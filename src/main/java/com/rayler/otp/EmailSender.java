package com.rayler.otp;

/** Sends verification / OTP emails. Implementations: console log (default) and SMTP. */
public interface EmailSender {
    void send(String toEmail, String subject, String text);

    /** HTML-capable email path; legacy providers safely fall back to plain text. */
    default void sendHtml(String toEmail, String subject, String html, String fallbackText) {
        send(toEmail, subject, fallbackText == null ? "" : fallbackText);
    }
}
