package se.kommunfix.municipality;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reads the municipality registry. */
public interface MunicipalityRepository extends JpaRepository<Municipality, String> {

    /**
     * The municipality whose boundary covers a WGS84 point (decimal degrees), found with the
     * spatial index. The point is converted to SWEREF 99 TM, the system the boundaries are stored
     * in. A point exactly on a shared border belongs to the municipality with the lowest code.
     *
     * <p>Only call this for points near Sweden: PostGIS cannot convert every point on Earth to
     * SWEREF 99 TM ({@link MunicipalityService} checks this first).
     */
    @Query(
            value =
                    """
                    select code, name, contact_email
                    from municipalities
                    where ST_Covers(boundary,
                                    ST_Transform(ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326), 3006))
                    order by code
                    limit 1
                    """,
            nativeQuery = true)
    Optional<Municipality> findCovering(
            @Param("latitude") double latitude, @Param("longitude") double longitude);
}
