package com.sunflower.pinpic.user.service.impl;

import com.sunflower.pinpic.common.exception.ExternalServiceException;
import com.sunflower.pinpic.user.service.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Service
@Slf4j
public class SmtpEmailServiceImpl implements EmailService {

    private final JavaMailSender mailSender;
    private final boolean mailEnabled;
    private final String fromAddress;
    private final String webBaseUrl;

    public SmtpEmailServiceImpl(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${app.mail.enabled:false}") boolean mailEnabled,
            @Value("${app.mail.from:no-reply@pinpic.sujalagrawal.in}") String fromAddress,
            @Value("${app.web-url:http://localhost:8080}") String webBaseUrl
    ) {
        this.mailSender = mailSenderProvider.getIfAvailable();
        this.mailEnabled = mailEnabled;
        this.fromAddress = fromAddress;
        this.webBaseUrl = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
    }

    @Override
    public void sendVerificationEmail(String toEmail, String name, String code) {
        String greeting = (name != null && !name.isBlank()) ? "Hi " + name + "," : "Hi,";
        String verifyLink = webBaseUrl + "/verify-email?email="
                + URLEncoder.encode(toEmail, StandardCharsets.UTF_8)
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8);

        String subject = "Verify your PinPic email";
        String body = greeting + "\n\n"
                + "Welcome to PinPic! Use the verification code below to verify your email address:\n\n"
                + "    " + code + "\n\n"
                + "Or open this link in your browser:\n"
                + verifyLink + "\n\n"
                + "This code expires in 15 minutes.\n"
                + "If you didn't create a PinPic account, you can safely ignore this email.\n\n"
                + "— The PinPic Team";

        sendEmail(toEmail, subject, body, "EMAIL_VERIFICATION", code);
    }

    @Override
    public void sendPasswordResetEmail(String toEmail, String name, String code) {
        String greeting = (name != null && !name.isBlank()) ? "Hi " + name + "," : "Hi,";
        String resetLink = webBaseUrl + "/reset-password?email="
                + URLEncoder.encode(toEmail, StandardCharsets.UTF_8)
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8);

        String subject = "Reset your PinPic password";
        String body = greeting + "\n\n"
                + "We received a request to reset your PinPic password. Use the code below to set a new password:\n\n"
                + "    " + code + "\n\n"
                + "Or open this link in your browser:\n"
                + resetLink + "\n\n"
                + "This code expires in 15 minutes.\n"
                + "If you didn't request a password reset, you can safely ignore this email.\n\n"
                + "— The PinPic Team";

        sendEmail(toEmail, subject, body, "PASSWORD_RESET", code);
    }

    private void sendEmail(String toEmail, String subject, String body, String purpose, String code) {
        if (!mailEnabled || mailSender == null) {
            log.info("[MAIL DISABLED] Would send {} email to {} (code: {}). Enable MAIL_ENABLED=true and configure SMTP to deliver real emails.",
                    purpose, toEmail, code);
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(toEmail);
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
        } catch (Exception e) {
            log.error("Failed to send {} email to {}", purpose, toEmail, e);
            throw new ExternalServiceException("Failed to send email. Please try again later.", e);
        }
    }
}
