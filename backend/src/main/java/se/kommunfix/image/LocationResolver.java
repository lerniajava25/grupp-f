package se.kommunfix.image;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import se.kommunfix.metadata.ImageMetadata;

/**
 * Chooses the position for an uploaded image. GPS in the image always wins. The device's position
 * is only used for a new photo, because otherwise the user has probably left the place. iOS often
 * removes GPS from an uploaded photo but keeps the capture time.
 */
class LocationResolver {

    static final Duration DEFAULT_MAX_AGE = Duration.ofMinutes(15);

    private final Duration maxAge;

    /**
     * @param maxAge how long before the upload the photo may have been taken (inclusive)
     */
    LocationResolver(Duration maxAge) {
        this.maxAge = maxAge;
    }

    ImageLocation resolve(
            ImageMetadata metadata, Optional<DevicePosition> device, Instant uploadedAt) {
        if (metadata.latitude().isPresent() && metadata.longitude().isPresent()) {
            return new ImageLocation(
                    LocationSource.EXIF,
                    metadata.latitude().get(),
                    metadata.longitude().get(),
                    null);
        }
        boolean isNew =
                metadata.originalTakenAt()
                        .filter(takenAt -> !takenAt.isAfter(uploadedAt))
                        .filter(takenAt -> !takenAt.isBefore(uploadedAt.minus(maxAge)))
                        .isPresent();
        return device.filter(position -> isNew)
                .map(p ->
                        new ImageLocation(
                                LocationSource.DEVICE,
                                p.latitude(),
                                p.longitude(),
                                p.accuracyMeters()))
                .orElse(ImageLocation.NONE);
    }
}
