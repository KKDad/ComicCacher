package org.stapledon.core.mail.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.stapledon.common.util.LogContext;

import lombok.extern.slf4j.Slf4j;

/**
 * SMTP-based mail service implementation.
 * Gracefully degrades when JavaMailSender is not configured (e.g., in tests).
 */
@Slf4j
@Service
public class GmailMailService implements MailService {

    private final JavaMailSender mailSender;

    @Value("${app.mail.from:noreply@comiccacher.local}")
    private String fromAddress;

    @Value("${app.mail.reset-url-base:http://localhost:3000/reset-password}")
    private String resetUrlBase;

    public GmailMailService(@Nullable JavaMailSender mailSender, @Value("${spring.mail.host:}") String mailHost) {
        // An empty spring.mail.host still gets a sender from Spring, one that can't send
        this.mailSender = mailHost.isBlank() ? null : mailSender;
        if (this.mailSender == null) {
            log.warn("Mail not configured (spring.mail.host is empty): password reset emails will not be sent");
        }
    }

    @Override
    public void sendPasswordResetEmail(String email, String resetToken) {
        if (mailSender == null) {
            log.warn("Mail not configured, password reset email for {} not sent", LogContext.maskEmail(email));
            return;
        }

        String resetLink = resetUrlBase + "?token=" + resetToken;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(email);
        message.setSubject("Password Reset Request");
        message.setText("You requested a password reset.\n\n"
                + "Click the link below to reset your password:\n"
                + resetLink + "\n\n"
                + "This link expires in 15 minutes.\n\n"
                + "If you did not request this, please ignore this email.");

        try {
            mailSender.send(message);
            log.info("Password reset email sent to {}", LogContext.maskEmail(email));
        } catch (MailException e) {
            // Not rethrown: an error only for known addresses would reveal which emails have accounts
            log.error("Failed to send password reset email to {}", LogContext.maskEmail(email), e);
        }
    }
}
