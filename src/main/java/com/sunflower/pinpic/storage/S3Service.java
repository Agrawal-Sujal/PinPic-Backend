package com.sunflower.pinpic.storage;

import com.amazonaws.HttpMethod;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.GeneratePresignedUrlRequest;
import com.amazonaws.services.s3.model.ObjectMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Map;
import java.util.HashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URL;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class S3Service {

    public static final Set<String> ALLOWED_IMAGE_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "webp", "gif", "heic", "heif"
    );

    private static final String UUID_REGEX = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final String EXT_REGEX = "(jpg|jpeg|png|webp|gif|heic|heif)";
    private static final Pattern SAFE_BASE_NAME_PATTERN = Pattern.compile("[^a-zA-Z0-9_-]");

    @Autowired
    private AmazonS3 s3Client;

    @Value("${aws.s3.bucket}")
    private String bucketName;

    @Value("${aws.s3.profile-bucket}")
    private String profileBucketName;

    public String generatePresignedUrl(String objectKey, HttpMethod httpMethod, int expirationInMinutes) {
        // Set the presigned URL to expire after specified minutes
        Date expiration = new Date();
        long expTimeMillis = expiration.getTime();
        expTimeMillis += 1000L * 60 * expirationInMinutes;
        expiration.setTime(expTimeMillis);

        // Generate the presigned URL
        GeneratePresignedUrlRequest generatePresignedUrlRequest =
                new GeneratePresignedUrlRequest(bucketName, objectKey)
                        .withMethod(httpMethod)
                        .withExpiration(expiration);

        URL url = s3Client.generatePresignedUrl(generatePresignedUrlRequest);
        return url.toString();
    }

    public String getUploadPresignedUrl(String objectKey) {
        // Default to 15 minutes for upload URLs
        return generatePresignedUrl(objectKey, HttpMethod.PUT, 15);
    }

    public String getPublicUrlForPhoto(String objectKey) {
        return s3Client.getUrl(bucketName, objectKey).toString();
    }

    public Map<String, Object> getObjectMetadata(String objectKey) {
        ObjectMetadata metadata = s3Client.getObjectMetadata(bucketName, objectKey);
        Map<String, Object> metadataMap = new HashMap<>();
        metadataMap.put("contentType", metadata.getContentType());
        metadataMap.put("contentLength", metadata.getContentLength());
        metadataMap.put("lastModified", metadata.getLastModified());
        metadataMap.put("userMetadata", metadata.getUserMetadata());
        return metadataMap;
    }

    public String generatePresignedUrlForBucket(String bucket, String objectKey, HttpMethod httpMethod, int expirationInMinutes) {
        Date expiration = new Date();
        long expTimeMillis = expiration.getTime();
        expTimeMillis += 1000L * 60 * expirationInMinutes;
        expiration.setTime(expTimeMillis);

        GeneratePresignedUrlRequest generatePresignedUrlRequest =
                new GeneratePresignedUrlRequest(bucket, objectKey)
                        .withMethod(httpMethod)
                        .withExpiration(expiration);

        URL url = s3Client.generatePresignedUrl(generatePresignedUrlRequest);
        return url.toString();
    }

    public String getProfileUploadPresignedUrl(String objectKey) {
        return generatePresignedUrlForBucket(profileBucketName, objectKey, HttpMethod.PUT, 15);
    }

    public String getPublicUrlForProfile(String objectKey) {
        return s3Client.getUrl(profileBucketName, objectKey).toString();
    }

    public boolean doesProfileObjectExist(String objectKey) {
        return s3Client.doesObjectExist(profileBucketName, objectKey);
    }

    public static String extractAllowedImageExtension(String rawNameOrExtension) {
        if (rawNameOrExtension == null || rawNameOrExtension.isBlank()) {
            throw new IllegalArgumentException("Image file name or extension is required");
        }
        String trimmed = rawNameOrExtension.trim();
        if (containsControlChars(trimmed)) {
            throw new IllegalArgumentException("Invalid characters in image file name or extension");
        }

        String base = stripDirectoryPath(trimmed);
        int dotIndex = base.lastIndexOf('.');
        String candidate = dotIndex >= 0 ? base.substring(dotIndex + 1) : base;
        String normalized = candidate.toLowerCase(Locale.ROOT);

        if (!ALLOWED_IMAGE_EXTENSIONS.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported image file extension");
        }
        return normalized;
    }

    public static String sanitizeBaseName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "photo";
        }
        String base = stripDirectoryPath(rawName.trim());
        int dotIndex = base.lastIndexOf('.');
        if (dotIndex > 0) {
            base = base.substring(0, dotIndex);
        }
        String sanitized = SAFE_BASE_NAME_PATTERN.matcher(base).replaceAll("_")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");
        if (sanitized.isEmpty()) {
            return "photo";
        }
        return sanitized.length() > 64 ? sanitized.substring(0, 64) : sanitized;
    }

    public static boolean isValidProfilePhotoKey(Long userId, String s3Key) {
        if (userId == null || s3Key == null || s3Key.isBlank()) {
            return false;
        }
        if (s3Key.contains("..") || s3Key.contains("\\") || containsControlChars(s3Key)) {
            return false;
        }
        String pattern = "^profiles/" + userId + "/" + UUID_REGEX + "\\." + EXT_REGEX + "$";
        return s3Key.matches(pattern);
    }

    public static boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static String stripDirectoryPath(String path) {
        int lastSlash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
    }
}
