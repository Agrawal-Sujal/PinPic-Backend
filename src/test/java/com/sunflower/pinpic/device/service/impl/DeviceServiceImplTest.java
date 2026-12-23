package com.sunflower.pinpic.device.service.impl;

import com.sunflower.pinpic.device.dto.DeviceRegistrationRequestDto;
import com.sunflower.pinpic.device.dto.DeviceResponseDto;
import com.sunflower.pinpic.device.entity.Device;
import com.sunflower.pinpic.device.repository.DeviceRepository;
import com.sunflower.pinpic.user.entity.User;
import com.sunflower.pinpic.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeviceServiceImplTest {

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private DeviceServiceImpl deviceService;

    private User authUser;

    @BeforeEach
    void setUp() {
        authUser = User.builder()
                .id(10L)
                .email("owner@example.com")
                .build();
    }

    @Test
    void registerOrGetDevice_rejectsUnauthenticatedEvenWithRequestUserId() {
        DeviceRegistrationRequestDto request = DeviceRegistrationRequestDto.builder()
                .device("Pixel")
                .userId(99L)
                .build();

        assertThrows(AccessDeniedException.class, () -> deviceService.registerOrGetDevice(request, null));
        assertThrows(AccessDeniedException.class, () -> deviceService.registerOrGetDevice(request, "   "));
        verifyNoInteractions(deviceRepository);
    }

    @Test
    void registerOrGetDevice_ignoresRequestUserIdAndBindsToAuthenticatedUser() {
        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> {
            Device saved = inv.getArgument(0);
            saved.setDeviceId(42L);
            return saved;
        });

        DeviceRegistrationRequestDto request = DeviceRegistrationRequestDto.builder()
                .device("Chrome")
                .userId(99L) // spoofed userId must be ignored
                .build();

        DeviceResponseDto response = deviceService.registerOrGetDevice(request, "owner@example.com");

        ArgumentCaptor<Device> captor = ArgumentCaptor.forClass(Device.class);
        verify(deviceRepository).save(captor.capture());
        assertEquals(10L, captor.getValue().getUserId());
        assertEquals(42L, response.getDeviceId());
        assertEquals(10L, response.getUserId());
    }

    @Test
    void registerOrGetDevice_rejectsUpdatingAnotherUsersDevice() {
        Device otherDevice = Device.builder()
                .deviceId(7L)
                .userId(99L)
                .device("VictimPhone")
                .build();

        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.findById(7L)).thenReturn(Optional.of(otherDevice));

        DeviceRegistrationRequestDto request = DeviceRegistrationRequestDto.builder()
                .deviceId("7")
                .device("AttackerBrowser")
                .build();

        assertThrows(AccessDeniedException.class,
                () -> deviceService.registerOrGetDevice(request, "owner@example.com"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void registerOrGetDevice_rejectsClaimingUnownedDevice() {
        Device orphanDevice = Device.builder()
                .deviceId(8L)
                .userId(null)
                .device("Orphan")
                .build();

        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.findById(8L)).thenReturn(Optional.of(orphanDevice));

        DeviceRegistrationRequestDto request = DeviceRegistrationRequestDto.builder()
                .deviceId("8")
                .device("Claimed")
                .build();

        assertThrows(AccessDeniedException.class,
                () -> deviceService.registerOrGetDevice(request, "owner@example.com"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void registerOrGetDevice_updatesOwnedDevice() {
        Device owned = Device.builder()
                .deviceId(5L)
                .userId(10L)
                .device("OldLabel")
                .lastAckCursor("10")
                .build();

        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.findById(5L)).thenReturn(Optional.of(owned));
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));

        DeviceRegistrationRequestDto request = DeviceRegistrationRequestDto.builder()
                .deviceId("5")
                .device("NewLabel")
                .userId(99L) // must not reassign ownership
                .lastAckCursor("25")
                .build();

        DeviceResponseDto response = deviceService.registerOrGetDevice(request, "owner@example.com");

        assertEquals(5L, response.getDeviceId());
        assertEquals(10L, response.getUserId());
        assertEquals("NewLabel", response.getDevice());
        assertEquals("25", response.getLastAckCursor());
        verify(deviceRepository).save(owned);
    }

    @Test
    void getDeviceById_returnsOwnedDevice() {
        Device owned = Device.builder()
                .deviceId(5L)
                .userId(10L)
                .device("MyPhone")
                .build();

        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.findById(5L)).thenReturn(Optional.of(owned));

        DeviceResponseDto response = deviceService.getDeviceById(5L, "owner@example.com");
        assertEquals(5L, response.getDeviceId());
        assertEquals(10L, response.getUserId());
    }

    @Test
    void getDeviceById_rejectsAnotherUsersDevice() {
        Device other = Device.builder()
                .deviceId(9L)
                .userId(99L)
                .device("OtherPhone")
                .build();

        when(userRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(authUser));
        when(deviceRepository.findById(9L)).thenReturn(Optional.of(other));

        assertThrows(AccessDeniedException.class,
                () -> deviceService.getDeviceById(9L, "owner@example.com"));
    }

    @Test
    void getDeviceById_rejectsUnauthenticated() {
        assertThrows(AccessDeniedException.class, () -> deviceService.getDeviceById(5L, null));
        verifyNoInteractions(deviceRepository);
    }
}
