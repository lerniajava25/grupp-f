package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

/**
 * Lantmäteriet's boundaries (migration V5) give the right municipality at 28 known places: the same
 * points as scripts/municipalities/check-known-points.sql, here run on every build through the real
 * {@link MunicipalityService}. A position in the territorial sea belongs to the coastal
 * municipality (point 27); open sea and foreign places belong to none (docs/api-municipalities.md).
 * The positions are landmark positions, accurate to about ±100 m.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MunicipalityService.class)
class MunicipalityKnownPointsTest {

    @Autowired private MunicipalityService service;

    @ParameterizedTest(name = "{0}: {3}")
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                     1 Stockholm, Gamla stan (Stortorget)          | 59.3251 | 18.0707 | 0180
                     2 Malmö, Västra hamnen (Turning Torso)         | 55.6131 | 12.9763 | 1280
                     3 Smögen harbour (Sotenäs)                     | 58.3540 | 11.2190 | 1427
                     4 Haparanda centre (border with Finland)       | 65.8355 | 24.1368 | 2583
                     5 Riksgränsen (border with Norway, Kiruna)     | 68.4256 | 18.1295 | 2584
                     6 Strömstad centre                             | 58.9367 | 11.1712 | 1486
                     7 Karolinska sjukhuset (Solna)                 | 59.3502 | 18.0333 | 0184
                     8 Friends Arena (Solna)                        | 59.3727 | 18.0004 | 0184
                     9 Kista centrum (Stockholm)                    | 59.4033 | 17.9443 | 0180
                    10 Danderyds sjukhus (Danderyd)                 | 59.3920 | 18.0420 | 0162
                    11 Arlanda airport (Sigtuna)                    | 59.6498 | 17.9238 | 0191
                    12 Liseberg (Göteborg)                          | 57.6953 | 11.9922 | 1480
                    13 Mölndal centrum                              | 57.6559 | 12.0139 | 1481
                    14 Lund cathedral                               | 55.7047 | 13.1935 | 1281
                    15 Uppsala cathedral                            | 59.8581 | 17.6331 | 0380
                    16 Lernacken, Öresund bridge (Malmö)            | 55.5651 | 12.9026 | 1280
                    17 Visby harbour (Gotland)                      | 57.6390 | 18.2860 | 0980
                    18 Kalmar castle                                | 56.6589 | 16.3561 | 0880
                    19 Ystad harbour                                | 55.4280 | 13.8240 | 1286
                    20 Gröna Lund, Djurgården (Stockholm)           | 59.3233 | 18.0961 | 0180
                    21 Lidingö centrum                              | 59.3667 | 18.1333 | 0186
                    27 Kattegatt, 8 km off Varberg (territorial sea) | 57.1000 | 12.1000 | 1383
                    """)
    void aSwedishPlaceIsInItsMunicipality(
            String place, double latitude, double longitude, String code) {
        assertThat(service.lookup(latitude, longitude).code()).as(place).isEqualTo(code);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    22 Tornio, Finland (1.5 km from Haparanda)   | 65.8481 | 24.1466
                    23 Halden, Norway (near Strömstad)           | 59.1243 | 11.3875
                    24 Copenhagen, Denmark                       | 55.6761 | 12.5683
                    25 Oslo, Norway                              | 59.9139 | 10.7522
                    26 Baltic Sea, far out (89 km from Gotland)  | 56.5000 | 19.5000
                    28 Kattegatt, 40 km off Varberg (open sea)   | 57.1000 | 11.5800
                    """)
    void aPlaceAbroadOrOnTheOpenSeaIsInNoMunicipality(
            String place, double latitude, double longitude) {
        assertThatThrownBy(() -> service.lookup(latitude, longitude))
                .as(place)
                .isInstanceOf(MunicipalityNotFoundException.class);
    }
}
