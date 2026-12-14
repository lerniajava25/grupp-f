package se.kommunfix.notification;

import java.util.Locale;

/**
 * Nothing may ever reach a real municipality: only an address in the reserved test domain {@value
 * #TEST_DOMAIN} passes. The same rule as the database CHECK {@code
 * municipalities_contact_email_placeholder} (migration V3), as a second layer in front of the mail
 * server. The domain is a constant on purpose, not a setting: allowing real addresses needs a code
 * change, a review and a new migration.
 */
final class RecipientGuard {

    static final String TEST_DOMAIN = "kommunfix.example";

    private RecipientGuard() {}

    /**
     * The address itself if it is a plain {@code local@kommunfix.example} address.
     *
     * @throws PermanentDeliveryFailureException otherwise; the message never repeats the address
     */
    static String requireTestAddress(String address) {
        if (!isTestAddress(address)) {
            throw new PermanentDeliveryFailureException(
                    "The recipient is not a test address under " + TEST_DOMAIN);
        }
        return address;
    }

    private static boolean isTestAddress(String address) {
        if (address == null) {
            return false;
        }
        int at = address.indexOf('@');
        if (at <= 0 || at != address.lastIndexOf('@')) {
            return false;
        }
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            // No spaces, line breaks, quotes or list separators: one plain address only.
            if (c <= ' ' || c >= 0x7f || c == '"' || c == ',' || c == ';' || c == '<' || c == '>') {
                return false;
            }
        }
        return address.substring(at + 1).toLowerCase(Locale.ROOT).equals(TEST_DOMAIN);
    }
}
