package se.kommunfix.notification;

/**
 * Who reported a case, for the "Anmälare" section of the municipality's email. Personal data:
 * {@link #toString()} shows nothing, so it can never end up in a log by accident.
 *
 * @param phone null if not given
 * @param address null if not given
 */
public record CaseReporter(
        String firstName, String lastName, String email, String phone, String address) {

    @Override
    public String toString() {
        return "CaseReporter[hidden]";
    }
}
