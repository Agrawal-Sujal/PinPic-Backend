package com.sunflower.pinpic.photo.service;

import com.sunflower.pinpic.photo.dto.InitiateUploadRequestDto;
import com.sunflower.pinpic.photo.dto.PhotoInitiateUploadResponseDto;
import com.sunflower.pinpic.photo.entity.Photo;
import com.sunflower.pinpic.photo.repository.PhotoRepository;
import com.sunflower.pinpic.storage.S3Service;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class PhotoService {

    @Autowired
    private PhotoRepository photoRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private S3Service s3Service;

    public PhotoInitiateUploadResponseDto initiateUpload(InitiateUploadRequestDto request, Long userId) {
        String uniqueId = UUID.randomUUID().toString();
        // Create s3 object key like: userId/uniqueId_filename
        String objectKey = userId + "/" + uniqueId + "_" + request.getName();

        String presignedUrl = s3Service.getUploadPresignedUrl(objectKey);
        String photoUrl = s3Service.getPublicUrlForPhoto(objectKey);

        return new PhotoInitiateUploadResponseDto(photoUrl, presignedUrl);
    }

    public void deletePhoto(Long photoId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userEmail));

        Photo photo = photoRepository.findById(photoId)
                .orElseThrow(() -> new IllegalArgumentException("Photo not found: " + photoId));

        if (!user.getId().equals(photo.getUserId())) {
            throw new IllegalArgumentException("Unauthorized to delete this photo");
        }

        LocalDateTime now = LocalDateTime.now();
        photo.setDeletedAt(now);
        photo.setEditedAt(now);
        photoRepository.save(photo);
    }

    public void deletePhotos(List<Long> photoIds, String userEmail) {
        if (photoIds == null || photoIds.isEmpty()) return;

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userEmail));

        List<Photo> photos = photoRepository.findAllById(photoIds);
        LocalDateTime now = LocalDateTime.now();
        for (Photo photo : photos) {
            if (user.getId().equals(photo.getUserId())) {
                photo.setDeletedAt(now);
                photo.setEditedAt(now);
            }
        }
        photoRepository.saveAll(photos);
    }
}
