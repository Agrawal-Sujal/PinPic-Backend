# PinPic Backend Project Structure

Spring Boot 4.1.0 (Java 17) backend for PinPic using PostgreSQL, Flyway migrations, Spring Security (JWT + Google ID token verification), and AWS S3.

```text
PinPic-Backend/src/main/
├── java/com/sunflower/pinpic/
│   ├── PinpicApplication.java                  // Spring Boot entry point
│   │
│   ├── common/                                 // Shared utilities & error handling
│   │   ├── HealthController.java               // /api/health and /actuator/health
│   │   ├── dto/
│   │   │   └── ErrorResponseDto.java
│   │   └── exception/
│   │       └── GlobalExceptionHandler.java
│   │
│   ├── config/
│   │   └── SecurityConfig.java                 // Stateless JWT security filter chain
│   │
│   ├── security/
│   │   ├── CustomUserDetailsService.java
│   │   ├── JwtAuthFilter.java
│   │   └── JwtTokenProvider.java
│   │
│   ├── storage/                                // AWS S3 integration
│   │   ├── S3Config.java
│   │   ├── S3Service.java                      // Presigned PUT upload & public URLs
│   │   └── S3TestController.java
│   │
│   ├── device/                                 // Client device registration
│   │   ├── controller/DeviceController.java
│   │   ├── dto/
│   │   │   ├── DeviceRegistrationRequestDto.java
│   │   │   └── DeviceResponseDto.java
│   │   ├── entity/Device.java
│   │   ├── repository/DeviceRepository.java
│   │   └── service/
│   │       ├── DeviceService.java
│   │       └── impl/DeviceServiceImpl.java
│   │
│   ├── user/                                   // Auth, profiles & follow graph
│   │   ├── controller/
│   │   │   ├── AuthController.java
│   │   │   ├── ProfilePhotoController.java
│   │   │   └── UserController.java
│   │   ├── dto/
│   │   │   ├── AuthResponseDto.java
│   │   │   ├── GoogleSignInRequestDto.java
│   │   │   ├── LoginRequestDto.java
│   │   │   ├── ProfilePhotoConfirmResponseDto.java
│   │   │   ├── ProfilePhotoInitiateRequestDto.java
│   │   │   ├── RegisterRequestDto.java
│   │   │   ├── SetUsernameRequestDto.java
│   │   │   ├── UpdateProfileRequestDto.java
│   │   │   └── UserProfileResponseDto.java
│   │   ├── entity/
│   │   │   ├── Follower.java
│   │   │   ├── Role.java
│   │   │   └── User.java
│   │   ├── repository/
│   │   │   ├── FollowerRepository.java
│   │   │   └── UserRepository.java
│   │   └── service/
│   │       ├── AuthService.java
│   │       ├── UserService.java
│   │       └── impl/
│   │           ├── AuthServiceImpl.java
│   │           └── UserServiceImpl.java
│   │
│   ├── photo/                                  // Photos, clusters & visibility
│   │   ├── controller/
│   │   │   ├── ClusterController.java
│   │   │   └── PhotoController.java
│   │   ├── dto/
│   │   │   ├── ClusterDto.java
│   │   │   ├── ConfirmUploadRequestDto.java
│   │   │   ├── DeletePhotosRequestDto.java
│   │   │   ├── InitiateUploadRequestDto.java
│   │   │   ├── InitiateUploadResponseDto.java
│   │   │   ├── PhotoInitiateUploadResponseDto.java
│   │   │   ├── UserClusterResponseDto.java
│   │   │   └── UserPhotoResponseDto.java
│   │   ├── entity/
│   │   │   ├── Cluster.java
│   │   │   ├── Location.java                   // @Embeddable (lat, lon, locationName)
│   │   │   ├── Photo.java
│   │   │   └── Visibility.java                 // PRIVATE, PUBLIC
│   │   ├── repository/
│   │   │   ├── ClusterRepository.java
│   │   │   └── PhotoRepository.java
│   │   └── service/
│   │       ├── ClusterService.java
│   │       └── PhotoService.java
│   │
│   └── sync/                                   // Offline-first delta sync engine
│       ├── controller/SyncController.java      // POST /api/sync/push, GET /api/sync/pull|/deltas
│       ├── dto/
│       │   ├── ClusterDeltaDto.java
│       │   ├── ClusterSyncDto.java
│       │   ├── DeltaSyncPullResponseDto.java
│       │   ├── PhotoDeltaDto.java
│       │   ├── PhotoSyncDto.java
│       │   ├── SyncIdMappingDto.java
│       │   ├── SyncPushRequestDto.java
│       │   └── SyncPushResponseDto.java
│       └── service/SyncService.java
│
└── resources/
    ├── application.properties
    ├── application-debug.properties
    ├── application-prod.properties
    └── db/migration/                           // Flyway SQL migrations
        ├── V1__init_schema.sql
        ├── V2__sync_triggers.sql
        ├── V3__replace_s3_key_with_photo_url_and_drop_is_deleted.sql
        └── V4__remove_friends_visibility.sql
```
