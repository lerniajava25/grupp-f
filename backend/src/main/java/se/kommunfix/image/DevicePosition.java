package se.kommunfix.image;

import java.util.Optional;

/**
 * The device's position at the upload, from the browser's geolocation.
 *
 * @param accuracyMeters null if the client did not send it
 */
public record DevicePosition(double latitude, double longitude, Double accuracyMeters) {

    /**
     * Reads the form fields. Empty fields count as missing; without any field there is no position.
     *
     * @throws InvalidPositionException if a value is not a number in range, or only one coordinate
     *     is sent
     */
    static Optional<DevicePosition> parse(
            String latitude, String longitude, String accuracyMeters) {
        Double lat = number("latitude", latitude, -90, 90);
        Double lon = number("longitude", longitude, -180, 180);
        Double accuracy = number("accuracyMeters", accuracyMeters, 0, Double.MAX_VALUE);
        if (lat == null && lon == null && accuracy == null) {
            return Optional.empty();
        }
        if (lat == null || lon == null) {
            throw new InvalidPositionException("Send both latitude and longitude, or neither.");
        }
        return Optional.of(new DevicePosition(lat, lon, accuracy));
    }

    private static Double number(String field, String value, double min, double max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        double number;
        try {
            number = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            number = Double.NaN;
        }
        if (number >= min && number <= max) { // false for NaN
            return number;
        }
        throw new InvalidPositionException(
                field
                        + (max == Double.MAX_VALUE
                                ? " must be a number of at least 0."
                                : " must be a number from "
                                        + (int) min
                                        + " to "
                                        + (int) max
                                        + "."));
    }

    /** Never prints the position: it is personal data (GDPR). */
    @Override
    public String toString() {
        return "DevicePosition[hidden]";
    }
}
