package se.kommunfix.cases;

import se.kommunfix.notification.CaseMessage;

/** Builds what the recipient gets about a case. */
final class CaseMessages {

    private CaseMessages() {}

    static CaseMessage of(Case reported) {
        return new CaseMessage(
                reported.getId(),
                reported.getTitle(),
                reported.getCategory().displayName(),
                reported.getDescription(),
                reported.getLatitude(),
                reported.getLongitude(),
                reported.getImageKey(),
                reported.getCreatedAt());
    }
}
