package com.sunflower.pinpic.photo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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

import java.time.LocalDateTime;

@Entity
@Table(name = "photos")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Photo {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long photoId;

    private Long userId;

    private Long clusterId;

    private String name;

    @Column(length = 1024)
    private String photoUrl;

    @Column(length = 1024)
    private String previewUrl;

    @Column(length = 1024)
    private String thumbnailUrl;

    private LocalDateTime takenAt;

    private LocalDateTime uploadedAt;

    private LocalDateTime editedAt;

    @Embedded
    private Location location;

    @Builder.Default
    @Column(nullable = false)
    private Boolean isLocationEdited = false;

    @Builder.Default
    @Column(nullable = false)
    private Boolean isDateEdited = false;

    private Double originalLatitude;

    private Double originalLongitude;

    private String originalLocationName;

    private LocalDateTime originalTakenAt;

    @Enumerated(EnumType.STRING)
    @Builder.Default
    private Visibility visibility = Visibility.PRIVATE;

    private Long size;

    private Long previewSize;

    private Long thumbnailSize;

    @Builder.Default
    @Column(nullable = false)
    private Long revision = 0L;

    @Column
    private LocalDateTime deletedAt;

    @Column(length = 64)
    private String lastModifiedDeviceId;

    @Column(length = 64)
    private String createdDeviceId;

    @Column(length = 64)
    private String clientLocalId;
}
