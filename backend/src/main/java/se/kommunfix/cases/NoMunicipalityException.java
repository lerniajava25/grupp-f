package se.kommunfix.cases;

/** The case has no municipality, so there is no one to send it to (D4). */
public class NoMunicipalityException extends RuntimeException {

    public NoMunicipalityException() {
        super("The case has no municipality to send it to.");
    }
}
