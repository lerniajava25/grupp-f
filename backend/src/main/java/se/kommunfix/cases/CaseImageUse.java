package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import se.kommunfix.image.ImageUse;

/** An image belongs to a case when any case, in any status, has its key. */
@Component
class CaseImageUse implements ImageUse {

    private final CaseRepository repository;

    CaseImageUse(CaseRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean belongsToACase(String objectKey) {
        return repository.existsByImageKey(UUID.fromString(objectKey));
    }
}
