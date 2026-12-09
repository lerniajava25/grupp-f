package se.kommunfix.municipality;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers "which municipality is this position in?". Stores nothing and logs nothing. */
@Service
public class MunicipalityService {

    /*
     * Sweden's extent in WGS84, rounded outwards from the bounding box Lantmäteriet publishes for
     * its municipality boundaries (STAC collection "kommun-lan-rike"). A point outside it cannot
     * be in a Swedish municipality, so the database is not asked. That also matters for
     * correctness: PostGIS cannot convert every point on Earth to SWEREF 99 TM (0° N 105° E gives
     * "Point outside of projection domain"), and inside this box it always can.
     */
    static final double MIN_LATITUDE = 54.9;
    static final double MAX_LATITUDE = 69.1;
    static final double MIN_LONGITUDE = 8.6;
    static final double MAX_LONGITUDE = 25.5;

    private final MunicipalityRepository repository;

    public MunicipalityService(MunicipalityRepository repository) {
        this.repository = repository;
    }

    /**
     * The municipality at a WGS84 position (decimal degrees, already range-checked).
     *
     * @throws MunicipalityNotFoundException if no municipality covers the position
     */
    @Transactional(readOnly = true)
    public MunicipalityResponse lookup(double latitude, double longitude) {
        return findAt(latitude, longitude)
                .map(MunicipalityResponse::from)
                .orElseThrow(MunicipalityNotFoundException::new);
    }

    /**
     * The municipality at a WGS84 position (decimal degrees, already range-checked), with its
     * contact address: for other packages that need the whole municipality (se.kommunfix.cases).
     * Empty if no municipality covers the position.
     */
    @Transactional(readOnly = true)
    public Optional<Municipality> findAt(double latitude, double longitude) {
        if (!inSwedensArea(latitude, longitude)) {
            return Optional.empty();
        }
        return repository.findCovering(latitude, longitude);
    }

    private static boolean inSwedensArea(double latitude, double longitude) {
        return latitude >= MIN_LATITUDE
                && latitude <= MAX_LATITUDE
                && longitude >= MIN_LONGITUDE
                && longitude <= MAX_LONGITUDE;
    }
}
