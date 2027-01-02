package com.sunflower.pinpic.user.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.sunflower.pinpic.common.exception.ConflictException;
import com.sunflower.pinpic.common.exception.EmailNotVerifiedException;
import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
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
import com.sunflower.pinpic.user.service.AuthService;
import com.sunflower.pinpic.user.service.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

@Service
@Slf4j
public class AuthServiceImpl implements AuthService {

    private static final int OTP_EXPIRY_MINUTES = 15;
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final AuthTokenRepository authTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final EmailService emailService;
    private final GoogleIdTokenVerifier googleVerifier;

    @Autowired
    public AuthServiceImpl(UserRepository userRepository,
                           AuthTokenRepository authTokenRepository,
                           PasswordEncoder passwordEncoder,
                           AuthenticationManager authenticationManager,
                           JwtTokenProvider jwtTokenProvider,
                           EmailService emailService,
                           @Value("${google.client.id}") String googleClientId) {
        this(
                userRepository,
                authTokenRepository,
                passwordEncoder,
                authenticationManager,
                jwtTokenProvider,
                emailService,
                new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), new GsonFactory())
                        .setAudience(Collections.singletonList(googleClientId))
                        .build()
        );
    }

    AuthServiceImpl(UserRepository userRepository,
                    AuthTokenRepository authTokenRepository,
                    PasswordEncoder passwordEncoder,
                    AuthenticationManager authenticationManager,
                    JwtTokenProvider jwtTokenProvider,
                    EmailService emailService,
                    GoogleIdTokenVerifier googleVerifier) {
        this.userRepository = userRepository;
        this.authTokenRepository = authTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtTokenProvider = jwtTokenProvider;
        this.emailService = emailService;
        this.googleVerifier = googleVerifier;
    }

    @Override
    public AuthResponseDto login(LoginRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.getPassword())
        );

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException("Please verify your email before logging in.");
        }

        String token = jwtTokenProvider.generateToken(user.getEmail());
        return new AuthResponseDto(token, user.getUsername(), user.getId(), user.getPictureUrl(), user.getEmail());
    }

    @Override
    @Transactional
    public MessageResponseDto register(RegisterRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        if (userRepository.findByEmail(email).isPresent()) {
            throw new ConflictException("Email already in use");
        }

        String name = request.getName() != null ? request.getName().trim() : null;
        if (name != null && name.isEmpty()) {
            name = null;
        }

        User user = User.builder()
                .name(name)
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .role(Role.USER)
                .emailVerified(false)
                .build();

        User saved = userRepository.save(user);
        String code = issueToken(saved, AuthTokenType.EMAIL_VERIFICATION);
        emailService.sendVerificationEmail(saved.getEmail(), saved.getName(), code);

        return new MessageResponseDto("Account created. Please check your email for a verification code.");
    }

    @Override
    @Transactional
    public AuthResponseDto googleSignIn(GoogleSignInRequestDto request) {
        if (request == null || request.getIdTokenString() == null || request.getIdTokenString().isBlank()) {
            throw new IllegalArgumentException("Invalid ID token");
        }
        try {
            GoogleIdToken idToken = googleVerifier.verify(request.getIdTokenString());
            if (idToken == null) {
                throw new IllegalArgumentException("Invalid ID token");
            }
            GoogleIdToken.Payload payload = idToken.getPayload();
            if (!Boolean.TRUE.equals(payload.getEmailVerified())) {
                throw new IllegalArgumentException("Email is not verified");
            }
            String rawEmail = payload.getEmail();
            if (rawEmail == null || rawEmail.isBlank()) {
                throw new IllegalArgumentException("Invalid ID token");
            }
            String email = normalizeEmail(rawEmail);
            Object rawName = payload.get("name");
            String trimmedName = rawName != null ? rawName.toString().trim() : null;
            final String name = (trimmedName != null && !trimmedName.isEmpty()) ? trimmedName : null;
            Object rawPicture = payload.get("picture");
            String pictureUrl = rawPicture != null ? rawPicture.toString() : null;

            User user = userRepository.findByEmail(email).map(existing -> {
                boolean updated = false;
                if (!existing.isEmailVerified()) {
                    existing.setEmailVerified(true);
                    updated = true;
                }
                if ((existing.getName() == null || existing.getName().isBlank()) && name != null) {
                    existing.setName(name);
                    updated = true;
                }
                if ((existing.getPictureUrl() == null || existing.getPictureUrl().isBlank()) && pictureUrl != null) {
                    existing.setPictureUrl(pictureUrl);
                    updated = true;
                }
                return updated ? userRepository.save(existing) : existing;
            }).orElseGet(() -> {
                User newUser = User.builder()
                        .email(email)
                        .role(Role.USER)
                        .name(name)
                        .pictureUrl(pictureUrl)
                        .emailVerified(true)
                        .build();
                return userRepository.save(newUser);
            });

            String token = jwtTokenProvider.generateToken(user.getEmail());
            return new AuthResponseDto(token, user.getUsername(), user.getId(), user.getPictureUrl(), user.getEmail());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Google ID token verification failed", e);
            throw new IllegalArgumentException("Invalid ID token");
        }
    }

    @Override
    @Transactional
    public AuthResponseDto verifyEmail(VerifyEmailRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired verification code."));

        if (user.isEmailVerified()) {
            String token = jwtTokenProvider.generateToken(user.getEmail());
            return new AuthResponseDto(token, user.getUsername(), user.getId(), user.getPictureUrl(), user.getEmail());
        }

        AuthToken authToken = consumeValidToken(user.getId(), AuthTokenType.EMAIL_VERIFICATION, request.getCode());
        authToken.setUsedAt(LocalDateTime.now());
        authTokenRepository.save(authToken);

        user.setEmailVerified(true);
        userRepository.save(user);

        String token = jwtTokenProvider.generateToken(user.getEmail());
        return new AuthResponseDto(token, user.getUsername(), user.getId(), user.getPictureUrl(), user.getEmail());
    }

    @Override
    @Transactional
    public MessageResponseDto resendVerification(EmailRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        Optional<User> userOpt = userRepository.findByEmail(email);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (!user.isEmailVerified() && isCooldownElapsed(user.getId(), AuthTokenType.EMAIL_VERIFICATION)) {
                String code = issueToken(user, AuthTokenType.EMAIL_VERIFICATION);
                emailService.sendVerificationEmail(user.getEmail(), user.getName(), code);
            }
        }

        return new MessageResponseDto("If an unverified account exists for that email, a verification code has been sent.");
    }

    @Override
    @Transactional
    public MessageResponseDto forgotPassword(EmailRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        Optional<User> userOpt = userRepository.findByEmail(email);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (isCooldownElapsed(user.getId(), AuthTokenType.PASSWORD_RESET)) {
                String code = issueToken(user, AuthTokenType.PASSWORD_RESET);
                emailService.sendPasswordResetEmail(user.getEmail(), user.getName(), code);
            }
        }

        return new MessageResponseDto("If an account exists for that email, a password reset code has been sent.");
    }

    @Override
    @Transactional
    public MessageResponseDto resetPassword(ResetPasswordRequestDto request) {
        String email = normalizeEmail(request.getEmail());
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired reset code."));

        AuthToken authToken = consumeValidToken(user.getId(), AuthTokenType.PASSWORD_RESET, request.getCode());
        authToken.setUsedAt(LocalDateTime.now());
        authTokenRepository.save(authToken);

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
        }
        userRepository.save(user);

        return new MessageResponseDto("Password has been reset successfully. You can now log in.");
    }

    private String issueToken(User user, AuthTokenType tokenType) {
        LocalDateTime now = LocalDateTime.now();
        authTokenRepository.invalidateActiveTokens(user.getId(), tokenType, now);

        String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        AuthToken token = AuthToken.builder()
                .user(user)
                .tokenHash(hashToken(code))
                .tokenType(tokenType)
                .expiresAt(now.plusMinutes(OTP_EXPIRY_MINUTES))
                .attempts(0)
                .createdAt(now)
                .build();
        authTokenRepository.save(token);
        return code;
    }

    private AuthToken consumeValidToken(Long userId, AuthTokenType tokenType, String code) {
        String invalidMessage = tokenType == AuthTokenType.EMAIL_VERIFICATION
                ? "Invalid or expired verification code."
                : "Invalid or expired reset code.";

        AuthToken authToken = authTokenRepository
                .findTopByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(userId, tokenType)
                .orElseThrow(() -> new IllegalArgumentException(invalidMessage));

        LocalDateTime now = LocalDateTime.now();
        if (authToken.getExpiresAt().isBefore(now) || authToken.getAttempts() >= MAX_OTP_ATTEMPTS) {
            authToken.setUsedAt(now);
            authTokenRepository.save(authToken);
            throw new IllegalArgumentException(invalidMessage);
        }

        String submittedHash = hashToken(code.trim());
        if (!MessageDigest.isEqual(
                authToken.getTokenHash().getBytes(StandardCharsets.UTF_8),
                submittedHash.getBytes(StandardCharsets.UTF_8))) {
            authToken.setAttempts(authToken.getAttempts() + 1);
            if (authToken.getAttempts() >= MAX_OTP_ATTEMPTS) {
                authToken.setUsedAt(now);
            }
            authTokenRepository.save(authToken);
            throw new IllegalArgumentException(invalidMessage);
        }

        return authToken;
    }

    private boolean isCooldownElapsed(Long userId, AuthTokenType tokenType) {
        return authTokenRepository.findTopByUserIdAndTokenTypeOrderByCreatedAtDesc(userId, tokenType)
                .map(latest -> latest.getCreatedAt().plus(RESEND_COOLDOWN).isBefore(LocalDateTime.now()))
                .orElse(true);
    }

    private static String normalizeEmail(String rawEmail) {
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    static String hashToken(String rawCode) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawCode.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
