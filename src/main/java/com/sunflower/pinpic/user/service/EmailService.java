package com.sunflower.pinpic.user.service;

public interface EmailService {
    void sendVerificationEmail(String toEmail, String name, String code);
    void sendPasswordResetEmail(String toEmail, String name, String code);
}
