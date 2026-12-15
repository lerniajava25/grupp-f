package se.kommunfix.cases;

import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseReporter;

/** Builds what the recipient gets about a case. Only for a case with a municipality. */
final class CaseMessages {

    private CaseMessages() {}

    static CaseMessage of(Case reported) {
        return new CaseMessage(
                reported.getId(),
                reported.getMunicipality().getContactEmail(),
                reported.getMunicipality().getName(),
                reported.getTitle(),
                reported.getCategory().displayName(),
                reported.getDescription(),
                reported.getLatitude(),
                reported.getLongitude(),
                reported.getImageKey(),
                reported.getCreatedAt(),
                reporter(reported.getReporter()));
    }

    private static CaseReporter reporter(Reporter reporter) {
        if (reporter == null) {
            return null;
        }
        return new CaseReporter(
                reporter.getFirstName(),
                reporter.getLastName(),
                reporter.getEmail(),
                reporter.getPhone(),
                reporter.getAddress());
    }
}
