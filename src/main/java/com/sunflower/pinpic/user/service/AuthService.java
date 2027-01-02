package com.sunflower.pinpic.user.service;

import com.sunflower.pinpic.user.dto.AuthResponseDto;
import com.sunflower.pinpic.user.dto.EmailRequestDto;
import com.sunflower.pinpic.user.dto.GoogleSignInRequestDto;
import com.sunflower.pinpic.user.dto.LoginRequestDto;
import com.sunflower.pinpic.user.dto.MessageResponseDto;
import com.sunflower.pinpic.user.dto.RegisterRequestDto;
import com.sunflower.pinpic.user.dto.ResetPasswordRequestDto;
import com.sunflower.pinpic.user.dto.VerifyEmailRequestDto;

public interface AuthService {
    AuthResponseDto login(LoginRequestDto request);
    MessageResponseDto register(RegisterRequestDto request);
    AuthResponseDto googleSignIn(GoogleSignInRequestDto request);
    AuthResponseDto verifyEmail(VerifyEmailRequestDto request);
    MessageResponseDto resendVerification(EmailRequestDto request);
    MessageResponseDto forgotPassword(EmailRequestDto request);
    MessageResponseDto resetPassword(ResetPasswordRequestDto request);
}
