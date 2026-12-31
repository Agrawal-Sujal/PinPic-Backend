package com.sunflower.pinpic.user.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.sunflower.pinpic.common.exception.ConflictException;
import com.sunflower.pinpic.common.exception.ResourceNotFoundException;
import com.sunflower.pinpic.security.JwtTokenProvider;
import com.sunflower.pinpic.user.dto.AuthResponseDto;
import com.sunflower.pinpic.user.dto.GoogleSignInRequestDto;
import com.sunflower.pinpic.user.dto.LoginRequestDto;
import com.sunflower.pinpic.user.dto.RegisterRequestDto;
import com.sunflower.pinpic.user.entity.Role;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import com.sunflower.pinpic.user.service.AuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Locale;

@Service
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final GoogleIdTokenVerifier googleVerifier;

    @Autowired
    public AuthServiceImpl(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           AuthenticationManager authenticationManager,
                           JwtTokenProvider jwtTokenProvider,
                           @Value("${google.client.id}") String googleClientId) {
        this(
                userRepository,
                passwordEncoder,
                authenticationManager,
                jwtTokenProvider,
                new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), new GsonFactory())
                        .setAudience(Collections.singletonList(googleClientId))
                        .build()
        );
    }

    AuthServiceImpl(UserRepository userRepository,
                    PasswordEncoder passwordEncoder,
                    AuthenticationManager authenticationManager,
                    JwtTokenProvider jwtTokenProvider,
                    GoogleIdTokenVerifier googleVerifier) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtTokenProvider = jwtTokenProvider;
        this.googleVerifier = googleVerifier;
    }

    @Override
    public AuthResponseDto login(LoginRequestDto request) {
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.getPassword())
        );

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String token = jwtTokenProvider.generateToken(user.getEmail());
        return new AuthResponseDto(token, user.getUsername(),user.getId(),user.getPictureUrl(),user.getEmail());
    }

    @Override
    @Transactional
    public void register(RegisterRequestDto request) {
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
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
                .build();

        userRepository.save(user);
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
            String email = rawEmail.trim().toLowerCase(Locale.ROOT);
            Object rawName = payload.get("name");
            String name = rawName != null ? rawName.toString().trim() : null;
            Object rawPicture = payload.get("picture");
            String pictureUrl = rawPicture != null ? rawPicture.toString() : null;

            User user = userRepository.findByEmail(email).orElseGet(() -> {
                User newUser = User.builder()
                        .email(email)
                        .role(Role.USER)
                        .name(name)
                        .pictureUrl(pictureUrl)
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
}
