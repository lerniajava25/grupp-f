package se.kommunfix.image;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the image upload ({@code kommunfix.image.*}, see application.properties). Checked at
 * startup.
 *
 * @param heicConverter the heif-convert program: a name on the PATH or a full path
 * @param heicTimeout the conversion is stopped after this time
 * @param devicePositionMaxAge the device's position is only used for a photo taken at most this
 *     long before the upload
 */
@Validated
@ConfigurationProperties("kommunfix.image")
record ImageProperties(
        @NotBlank String heicConverter,
        @NotNull Duration heicTimeout,
        @NotNull Duration devicePositionMaxAge) {}
