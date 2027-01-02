package com.sunflower.pinpic.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "users")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    private String email;
    
    private String password;
    
    @Enumerated(EnumType.STRING)
    private Role role;
    
    @Column(unique = true)
    private String username;
    
    private String mobileNumber;
    
    private String name;
    
    private String locale;
    
    @Column(length = 1024)
    private String pictureUrl;
    
    @Column(columnDefinition = "integer default 0", nullable = false)
    @Builder.Default
    private int followerCount = 0;
    
    @Column(columnDefinition = "integer default 0", nullable = false)
    @Builder.Default
    private int followingCount = 0;

    @Column(name = "email_verified", columnDefinition = "boolean default false", nullable = false)
    @Builder.Default
    private boolean emailVerified = false;
}
