package com.sunflower.pinpic.user.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.sunflower.pinpic.security.JwtTokenProvider;
import com.sunflower.pinpic.user.dto.AuthResponseDto;
import com.sunflower.pinpic.user.dto.GoogleSignInRequestDto;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private GoogleIdTokenVerifier googleVerifier;

    @Mock
    private GoogleIdToken idToken;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                passwordEncoder,
                authenticationManager,
                jwtTokenProvider,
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
    void googleSignIn_allowsMissingNameAndNormalizesEmail() throws Exception {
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
        assertEquals("jwt-123", res.getJwt());
        assertEquals("user@example.com", res.getEmailId());
    }
}
