package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads and writes {@link Case} rows. Spring Data creates the implementation at startup. Only
 * {@link CaseService} uses it; controllers never do (ArchUnit).
 */
public interface CaseRepository extends JpaRepository<Case, UUID> {}
