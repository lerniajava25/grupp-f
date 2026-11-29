package archfixture.cycle.geo;

import archfixture.cycle.cases.CaseHandler;

/** Violation: geo -> cases while cases -> geo. */
public class GeoLookup {

    public Object handler() {
        return new CaseHandler();
    }
}
