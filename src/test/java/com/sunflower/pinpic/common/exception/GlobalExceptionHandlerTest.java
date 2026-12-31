package com.sunflower.pinpic.common.exception;

import com.sunflower.pinpic.common.dto.ErrorResponseDto;
import com.sunflower.pinpic.user.dto.RegisterRequestDto;
import com.sunflower.pinpic.user.dto.SetUsernameRequestDto;
import com.sunflower.pinpic.user.dto.UpdateProfileRequestDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void generalExceptionDoesNotLeakRawMessage() {
        ResponseEntity<ErrorResponseDto> res = handler.handleGeneralException(new RuntimeException("SQL secret detail"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, res.getStatusCode());
        assertEquals("An unexpected error occurred", res.getBody().getError());
    }

    @Test
    void mapsSpecificExceptionsToExpectedStatuses() {
        assertEquals(HttpStatus.NOT_FOUND, handler.handleResourceNotFoundException(new ResourceNotFoundException("missing")).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, handler.handleConflictException(new ConflictException("dup")).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, handler.handleDataIntegrityViolationException(new DataIntegrityViolationException("constraint")).getStatusCode());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, handler.handleExternalServiceException(new ExternalServiceException("down", null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, handler.handleAccessDeniedException(new AccessDeniedException("no")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, handler.handleIllegalArgumentException(new IllegalArgumentException("bad")).getStatusCode());
    }

    @Test
    void dtoValidationRejectsInvalidInputsAndAllowsClearingUrls() {
        RegisterRequestDto shortPwd = new RegisterRequestDto();
        shortPwd.setEmail("user@example.com");
        shortPwd.setPassword("short");
        assertFalse(validator.validate(shortPwd).isEmpty());

        SetUsernameRequestDto badUsername = new SetUsernameRequestDto();
        badUsername.setUsername("bad user!");
        assertFalse(validator.validate(badUsername).isEmpty());

        UpdateProfileRequestDto badUrl = UpdateProfileRequestDto.builder()
                .pictureUrl("javascript:alert(1)")
                .build();
        assertFalse(validator.validate(badUrl).isEmpty());

        UpdateProfileRequestDto blobUrl = UpdateProfileRequestDto.builder()
                .pictureUrl("blob:http://localhost:8081/abc")
                .build();
        assertFalse(validator.validate(blobUrl).isEmpty());

        UpdateProfileRequestDto clearFields = UpdateProfileRequestDto.builder()
                .mobileNumber("")
                .pictureUrl("")
                .build();
        assertTrue(validator.validate(clearFields).isEmpty());
    }
}
