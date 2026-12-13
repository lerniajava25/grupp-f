package se.kommunfix.cases;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import se.kommunfix.user.AccountPrincipal;
import se.kommunfix.user.Role;

/**
 * What a request presents to open a case: the logged-in CITIZEN's account id (null otherwise) and
 * the case keys it carries. {@link CaseAccess} decides. Never logged (holds keys).
 *
 * @param citizenId the account id if a CITIZEN is logged in; null for anonymous callers and staff
 * @param keys every {@value CaseKey#COOKIE} cookie value the request carries
 */
record CaseProof(UUID citizenId, List<String> keys) {

    CaseProof {
        keys = List.copyOf(keys);
    }

    static CaseProof anonymous(List<String> keys) {
        return new CaseProof(null, keys);
    }

    static CaseProof citizen(UUID citizenId, List<String> keys) {
        return new CaseProof(citizenId, keys);
    }

    /** The proof of a request: its case-key cookies and, for a CITIZEN, the account (D9, D10). */
    static CaseProof of(HttpServletRequest request, AccountPrincipal principal) {
        List<String> keys = new ArrayList<>();
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (CaseKey.COOKIE.equals(cookie.getName())) {
                    keys.add(cookie.getValue());
                }
            }
        }
        boolean citizen = principal != null && principal.role() == Role.CITIZEN;
        return new CaseProof(citizen ? principal.id() : null, keys);
    }

    @Override
    public String toString() {
        return "CaseProof["
                + (citizenId != null ? "citizen" : "anonymous")
                + ", "
                + keys.size()
                + " keys]";
    }
}
