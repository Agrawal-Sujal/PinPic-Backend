package com.sunflower.pinpic.user.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.sunflower.pinpic.common.exception.EmailNotVerifiedException;
import com.sunflower.pinpic.security.JwtTokenProvider;
import com.sunflower.pinpic.user.dto.AuthResponseDto;
import com.sunflower.pinpic.user.dto.EmailRequestDto;
import com.sunflower.pinpic.user.dto.GoogleSignInRequestDto;
import com.sunflower.pinpic.user.dto.LoginRequestDto;
import com.sunflower.pinpic.user.dto.MessageResponseDto;
import com.sunflower.pinpic.user.dto.RegisterRequestDto;
import com.sunflower.pinpic.user.dto.ResetPasswordRequestDto;
import com.sunflower.pinpic.user.dto.VerifyEmailRequestDto;
import com.sunflower.pinpic.user.entity.AuthToken;
import com.sunflower.pinpic.user.entity.AuthTokenType;
import com.sunflower.pinpic.user.entity.Role;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.AuthTokenRepository;
import com.sunflower.pinpic.user.repository.UserRepository;
import com.sunflower.pinpic.user.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuthTokenRepository authTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private EmailService emailService;

    @Mock
    private GoogleIdTokenVerifier googleVerifier;

    @Mock
    private GoogleIdToken idToken;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                authTokenRepository,
                passwordEncoder,
                authenticationManager,
                jwtTokenProvider,
                emailService,
                googleVerifier
        );
    }

    private GoogleSignInRequestDto googleRequest(String token) {
        GoogleSignInRequestDto req = new GoogleSignInRequestDto();
        req.setIdTokenString(token);
        return req;
    }

    @Test
    void googleSignIn_rejectsUnverifiedEmail() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("user@example.com");
        payload.setEmailVerified(false);

        when(googleVerifier.verify("tok")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> authService.googleSignIn(googleRequest("tok")));
        assertEquals("Email is not verified", ex.getMessage());
        verify(userRepository, never()).save(any());
    }

    @Test
    void googleSignIn_rejectsNullEmailVerified() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("user@example.com");

        when(googleVerifier.verify("tok")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> authService.googleSignIn(googleRequest("tok")));
        assertEquals("Email is not verified", ex.getMessage());
    }

    @Test
    void googleSignIn_rejectsNullTokenResult() throws Exception {
        when(googleVerifier.verify("bad")).thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> authService.googleSignIn(googleRequest("bad")));
        assertEquals("Invalid ID token", ex.getMessage());
    }

    @Test
    void googleSignIn_sanitizesVerifierExceptionMessage() throws Exception {
        when(googleVerifier.verify("boom")).thenThrow(new RuntimeException("secret internal verifier detail"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> authService.googleSignIn(googleRequest("boom")));
        assertEquals("Invalid ID token", ex.getMessage());
    }

    @Test
    void googleSignIn_allowsMissingNameAndNormalizesEmailAndMarksVerified() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("  User@Example.COM ");
        payload.setEmailVerified(true);

        when(googleVerifier.verify("good")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(7L);
            return u;
        });
        when(jwtTokenProvider.generateToken("user@example.com")).thenReturn("jwt-123");

        AuthResponseDto res = authService.googleSignIn(googleRequest("good"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals("user@example.com", captor.getValue().getEmail());
        assertNull(captor.getValue().getName());
        assertNull(captor.getValue().getPictureUrl());
        assertTrue(captor.getValue().isEmailVerified());
        assertEquals("jwt-123", res.getJwt());
        assertEquals("user@example.com", res.getEmailId());
    }

    @Test
    void login_rejectsUnverifiedEmail() {
        User unverified = User.builder()
                .id(1L)
                .email("u@example.com")
                .password("encoded")
                .role(Role.USER)
                .emailVerified(false)
                .build();
        when(userRepository.findByEmail("u@example.com")).thenReturn(Optional.of(unverified));

        LoginRequestDto req = new LoginRequestDto();
        req.setEmail("u@example.com");
        req.setPassword("password123");

        assertThrows(EmailNotVerifiedException.class, () -> authService.login(req));
        verify(jwtTokenProvider, never()).generateToken(any());
    }

    @Test
    void register_createsUnverifiedUserAndSendsVerificationEmail() {
        RegisterRequestDto req = new RegisterRequestDto();
        req.setName("Jane Doe");
        req.setEmail("Jane@Example.com");
        req.setPassword("password123");

        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("password123")).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(42L);
            return u;
        });

        MessageResponseDto res = authService.register(req);

        assertNotNull(res.getMessage());
        verify(emailService).sendVerificationEmail(eq("jane@example.com"), eq("Jane Doe"), argThat(code -> code.matches("\\d{6}")));
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertFalse(captor.getValue().isEmailVerified());
        assertEquals("Jane Doe", captor.getValue().getName());
    }

    @Test
    void verifyEmail_marksUserVerifiedAndReturnsJwt() {
        User user = User.builder()
                .id(10L)
                .email("u@example.com")
                .role(Role.USER)
                .emailVerified(false)
                .build();
        AuthToken token = AuthToken.builder()
                .id(99L)
                .user(user)
                .tokenHash(AuthServiceImpl.hashToken("123456"))
                .tokenType(AuthTokenType.EMAIL_VERIFICATION)
                .expiresAt(LocalDateTime.now().plusMinutes(10))
                .createdAt(LocalDateTime.now().minusMinutes(1))
                .build();

        when(userRepository.findByEmail("u@example.com")).thenReturn(Optional.of(user));
        when(authTokenRepository.findTopByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                10L, AuthTokenType.EMAIL_VERIFICATION)).thenReturn(Optional.of(token));
        when(jwtTokenProvider.generateToken("u@example.com")).thenReturn("jwt-verified");

        VerifyEmailRequestDto req = new VerifyEmailRequestDto();
        req.setEmail("u@example.com");
        req.setCode("123456");

        AuthResponseDto res = authService.verifyEmail(req);

        assertTrue(user.isEmailVerified());
        assertNotNull(token.getUsedAt());
        assertEquals("jwt-verified", res.getJwt());
    }

    @Test
    void forgotPassword_returnsGenericMessageForUnknownEmail() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        EmailRequestDto req = new EmailRequestDto();
        req.setEmail("missing@example.com");

        MessageResponseDto res = authService.forgotPassword(req);

        assertNotNull(res.getMessage());
        verify(emailService, never()).sendPasswordResetEmail(any(), any(), any());
    }

    @Test
    void resetPassword_updatesPasswordAndMarksVerified() {
        User user = User.builder()
                .id(11L)
                .email("u@example.com")
                .password("old-hash")
                .role(Role.USER)
                .emailVerified(false)
                .build();
        AuthToken token = AuthToken.builder()
                .id(100L)
                .user(user)
                .tokenHash(AuthServiceImpl.hashToken("654321"))
                .tokenType(AuthTokenType.PASSWORD_RESET)
                .expiresAt(LocalDateTime.now().plusMinutes(10))
                .createdAt(LocalDateTime.now().minusMinutes(1))
                .build();

        when(userRepository.findByEmail("u@example.com")).thenReturn(Optional.of(user));
        when(authTokenRepository.findTopByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                11L, AuthTokenType.PASSWORD_RESET)).thenReturn(Optional.of(token));
        when(passwordEncoder.encode("newPassword123")).thenReturn("new-hash");

        ResetPasswordRequestDto req = new ResetPasswordRequestDto();
        req.setEmail("u@example.com");
        req.setCode("654321");
        req.setNewPassword("newPassword123");

        MessageResponseDto res = authService.resetPassword(req);

        assertEquals("new-hash", user.getPassword());
        assertTrue(user.isEmailVerified());
        assertNotNull(token.getUsedAt());
        assertNotNull(res.getMessage());
    }
}
