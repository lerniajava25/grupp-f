package se.kommunfix.road;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reads the road owner data. */
public interface RoadSegmentRepository extends JpaRepository<RoadSegment, Integer> {

    /**
     * The segment nearest to a WGS84 point (decimal degrees) within {@code metres}, found with the
     * spatial index. The geometry is stored as geography, so distances are in metres. Of two
     * segments at the same distance, the lowest id wins, so the answer is always the same.
     */
    @Query(
            value =
                    """
                    select id, owner, road_number
                    from road_segments
                    where ST_DWithin(geom, ST_MakePoint(:longitude, :latitude)::geography, :metres)
                    order by ST_Distance(geom, ST_MakePoint(:longitude, :latitude)::geography), id
                    limit 1
                    """,
            nativeQuery = true)
    Optional<RoadSegment> findNearest(
            @Param("latitude") double latitude,
            @Param("longitude") double longitude,
            @Param("metres") double metres);
}
