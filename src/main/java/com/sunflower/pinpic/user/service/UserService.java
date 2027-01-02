package com.sunflower.pinpic.user.service;

import com.sunflower.pinpic.photo.dto.InitiateUploadResponseDto;
import com.sunflower.pinpic.user.dto.UpdateProfileRequestDto;
import com.sunflower.pinpic.user.dto.UserProfileResponseDto;

import java.util.List;

public interface UserService {
    void setUsername(String email, String username);
    UserProfileResponseDto getProfile(String email);
    void updateProfile(String email, UpdateProfileRequestDto requestDto);
    
    void follow(String email, Long followingId);
    void unfollow(String email, Long followingId);
    List<UserProfileResponseDto> getFollowers(String email, Long userId);
    List<UserProfileResponseDto> getFollowings(String email, Long userId);
    List<UserProfileResponseDto> searchUsers(String email, String query);
    UserProfileResponseDto getUserProfileById(String email, Long userId);
    com.sunflower.pinpic.common.dto.PagedResponseDto<com.sunflower.pinpic.photo.dto.UserPhotoResponseDto> getUserPhotos(String email, Long userId, int page, int size);

    List<com.sunflower.pinpic.photo.dto.UserClusterResponseDto> getUserClusters(String email, Long userId);
    
    InitiateUploadResponseDto initiateProfilePhotoUpload(String email, String extension);
    com.sunflower.pinpic.user.dto.ProfilePhotoConfirmResponseDto confirmProfilePhotoUpload(String email, String s3Key);
    void deleteAccount(String email);
}
