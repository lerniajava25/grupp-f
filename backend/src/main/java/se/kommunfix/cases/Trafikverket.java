package se.kommunfix.cases;

/**
 * The recipient of road cases on state roads (docs/api-road-owners.md). The address is a
 * placeholder in the reserved test domain, like the municipalities' (RecipientGuard refuses
 * anything else); a real address needs a code change and a review.
 */
final class Trafikverket {

    static final String NAME = "Trafikverket";

    static final String ADDRESS = "trafikverket@kommunfix.example";

    private Trafikverket() {}
}
