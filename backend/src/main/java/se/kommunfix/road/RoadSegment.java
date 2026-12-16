package se.kommunfix.road;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One road segment from NVDB (table {@code road_segments}, migration V8). Rows come only from
 * migrations; the application never changes them. The {@code geom} column is deliberately not
 * mapped: it is only used inside the database ({@link RoadSegmentRepository#findNearest}).
 */
@Entity
@Table(name = "road_segments")
public class RoadSegment {

    @Id private Integer id;

    /**
     * STATE, MUNICIPAL or PRIVATE; null if NVDB gives another type. Read as text, see {@link
     * RoadOwner}.
     */
    @Column(length = 16)
    private String owner;

    @Column(length = 32)
    private String roadNumber;

    /** Only for JPA. */
    protected RoadSegment() {}

    /** Only for tests: real rows come from migrations. */
    RoadSegment(int id, String owner, String roadNumber) {
        this.id = id;
        this.owner = owner;
        this.roadNumber = roadNumber;
    }

    public String getOwner() {
        return owner;
    }

    public String getRoadNumber() {
        return roadNumber;
    }
}
