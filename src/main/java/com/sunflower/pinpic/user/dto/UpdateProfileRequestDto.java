package com.sunflower.pinpic.user.dto;

import com.sunflower.pinpic.common.validation.ValidHttpUrl;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequestDto {
    @Size(max = 100, message = "Name must be at most 100 characters")
    private String name;

    @Size(max = 20, message = "Mobile number must be at most 20 characters")
    @Pattern(regexp = "^$|^[+0-9()\\s-]{5,20}$", message = "Invalid mobile number format")
    private String mobileNumber;

    @Size(max = 20, message = "Locale must be at most 20 characters")
    private String locale;

    @Size(max = 1024, message = "Picture URL must be at most 1024 characters")
    @ValidHttpUrl(message = "Picture URL must use http or https scheme")
    private String pictureUrl;
}
