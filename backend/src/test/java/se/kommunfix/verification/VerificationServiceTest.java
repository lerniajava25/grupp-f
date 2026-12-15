package se.kommunfix.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link VerificationService} against the real PostGIS test database. Every call commits (no test
 * transaction), as in the application: a wrong code must count even though the call fails. The
 * database is shared, so every test uses addresses of its own. The mailer is a mock that hands the
 * test the code.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({VerificationService.class, CodeHasher.class, VerificationServiceTest.Clocks.class})
@ExtendWith(OutputCaptureExtension.class)
class VerificationServiceTest {

    @TestConfiguration
    static class Clocks {
        @Bean
        TestClock clock() {
            return new TestClock();
        }
    }

    @Autowired private VerificationService verification;
    @Autowired private TestClock clock;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private CodeMailer mailer;

    private String email;

    @BeforeEach
    void anAddressOfThisTest() {
        reset(mailer);
        email = "anna." + UUID.randomUUID() + "@example.se";
    }

    /** Sends a code to {@code address} and returns what the mailer got. */
    private String sendCode(String address) {
        verification.sendCode(address);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, org.mockito.Mockito.atLeastOnce()).send(anyString(), code.capture());
        return code.getValue();
    }

    private static String other(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    // ---------------------------------------------------------------- sending

    @Test
    void sendCodeMailsASixDigitCodeToTheAddress() {
        verification.sendCode(email);

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer).send(eq(email), code.capture());
        assertThat(code.getValue()).matches("[0-9]{6}");
    }

    @Test
    void theCodeIsStoredOnlyAsAHash() {
        String code = sendCode(email);

        List<Map<String, Object>> rows =
                jdbc.queryForList("select * from email_verification where email = ?", email);
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        byte[] hash = (byte[]) row.get("code_hash");
        assertThat(hash).hasSize(32).isNotEqualTo(code.getBytes(StandardCharsets.UTF_8));
        for (Object value : row.values()) {
            if (value instanceof String text) {
                assertThat(text).doesNotContain(code);
            }
        }
    }

    @Test
    void theAddressIsStoredTrimmedAndInLowerCase() {
        verification.sendCode("  Anna.Andersson." + email.substring(5).toUpperCase() + " ");

        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from email_verification where email = ?",
                                Integer.class,
                                "anna.andersson." + email.substring(5)))
                .isEqualTo(1);
    }

    @Test
    void aFourthCodeMailWithinTenMinutesIsRefusedWithTheTimeToWait() {
        sendCode(email);
        clock.advance(Duration.ofMinutes(2));
        sendCode(email);
        sendCode(email);
        clock.advance(Duration.ofMinutes(3));

        assertThatThrownBy(() -> verification.sendCode(email))
                .isInstanceOf(TooManyCodeMailsException.class)
                .extracting(e -> ((TooManyCodeMailsException) e).retryAfter())
                .isEqualTo(Duration.ofMinutes(5));
        verify(mailer, times(3)).send(eq(email), anyString());
    }

    @Test
    void theLimitCountsTheAddressInAnyCase() {
        sendCode(email);
        sendCode(email.toUpperCase());
        sendCode(" " + email);

        assertThatThrownBy(() -> verification.sendCode(email))
                .isInstanceOf(TooManyCodeMailsException.class);
    }

    @Test
    void afterTenMinutesTheOldestCodeMailNoLongerCounts() {
        sendCode(email);
        clock.advance(Duration.ofMinutes(1));
        sendCode(email);
        sendCode(email);
        clock.advance(Duration.ofMinutes(9));

        verification.sendCode(email);

        verify(mailer, times(4)).send(eq(email), anyString());
    }

    @Test
    void theLimitIsPerAddress() {
        sendCode(email);
        sendCode(email);
        sendCode(email);
        String someoneElse = "eva." + UUID.randomUUID() + "@example.se";

        verification.sendCode(someoneElse);

        verify(mailer).send(eq(someoneElse), anyString());
    }

    @Test
    void aMailThatCannotBeSentIsReportedWithoutTheAddress() {
        doThrow(new CodeMailFailedException("The code mail could not be sent"))
                .when(mailer)
                .send(eq(email), anyString());

        assertThatThrownBy(() -> verification.sendCode(email))
                .isInstanceOf(CodeMailFailedException.class)
                .hasMessageNotContaining("anna");
    }

    // ---------------------------------------------------------------- confirming

    @Test
    void theRightCodeVerifiesTheAddress() {
        String code = sendCode(email);

        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void theAddressMatchesInAnyCaseAndWithSpaces() {
        String code = sendCode(email);

        assertThat(verification.confirm(" " + email.toUpperCase() + " ", code))
                .isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void aCodeWorksOnlyOnce() {
        String code = sendCode(email);
        verification.confirm(email, code);

        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.EXPIRED);
    }

    @Test
    void aCodeOfAnotherAddressDoesNotWork() {
        String code = sendCode(email);

        assertThat(verification.confirm("eva." + UUID.randomUUID() + "@example.se", code))
                .isEqualTo(VerificationResult.EXPIRED);
        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void withoutACodeThereIsNothingToConfirm() {
        assertThat(verification.confirm(email, "123456")).isEqualTo(VerificationResult.EXPIRED);
    }

    @Test
    void aCodeIsValidForTenMinutes() {
        String code = sendCode(email);
        clock.advance(Duration.ofMinutes(10).minusSeconds(1));

        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void aCodeOlderThanTenMinutesHasExpired() {
        String code = sendCode(email);
        clock.advance(Duration.ofMinutes(10));

        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.EXPIRED);
    }

    @Test
    void aWrongCodeIsWrong() {
        String code = sendCode(email);

        assertThat(verification.confirm(email, other(code)))
                .isEqualTo(VerificationResult.WRONG_CODE);
        assertThat(verification.confirm(email, code)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void theFifthWrongCodeEndsTheCodeEvenForTheRightOne() {
        String code = sendCode(email);
        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThat(verification.confirm(email, other(code)))
                    .isEqualTo(VerificationResult.WRONG_CODE);
        }

        assertThat(verification.confirm(email, other(code)))
                .isEqualTo(VerificationResult.TOO_MANY_ATTEMPTS);
        assertThat(verification.confirm(email, code))
                .isEqualTo(VerificationResult.TOO_MANY_ATTEMPTS);
    }

    @Test
    void onlyTheNewestCodeCounts() {
        String first = sendCode(email);
        String second = sendCode(email);
        if (first.equals(second)) {
            second = sendCode(email);
        }

        assertThat(verification.confirm(email, first)).isEqualTo(VerificationResult.WRONG_CODE);
        assertThat(verification.confirm(email, second)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void aNewCodeGivesFiveNewAttempts() {
        String code = sendCode(email);
        for (int attempt = 1; attempt <= 5; attempt++) {
            verification.confirm(email, other(code));
        }

        String next = sendCode(email);

        assertThat(verification.confirm(email, next)).isEqualTo(VerificationResult.VERIFIED);
    }

    @Test
    void parallelGuessesNeverGetMoreThanFiveAttempts() throws Exception {
        String code = sendCode(email);
        List<Callable<VerificationResult>> guesses = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            guesses.add(() -> verification.confirm(email, other(code)));
        }

        List<VerificationResult> results = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(3)) {
            for (Future<VerificationResult> result : threads.invokeAll(guesses)) {
                results.add(result.get());
            }
        }

        assertThat(results).filteredOn(VerificationResult.WRONG_CODE::equals).hasSize(4);
        assertThat(results).filteredOn(VerificationResult.TOO_MANY_ATTEMPTS::equals).hasSize(8);
        assertThat(verification.confirm(email, code))
                .isEqualTo(VerificationResult.TOO_MANY_ATTEMPTS);
    }

    @Test
    void aCodeInTheWrongFormatIsWrongWithoutAQuery() {
        sendCode(email);

        assertThat(verification.confirm(email, "12345")).isEqualTo(VerificationResult.WRONG_CODE);
        assertThat(verification.confirm(email, null)).isEqualTo(VerificationResult.WRONG_CODE);
    }

    // ---------------------------------------------------------------- privacy and clean-up

    @Test
    void neitherTheAddressNorTheCodeIsLogged(CapturedOutput output) {
        String code = sendCode(email);
        verification.confirm(email, other(code));
        verification.confirm(email, code);

        assertThat(output.getAll()).doesNotContain(email).doesNotContain(code);
    }

    @Test
    void codesOlderThanADayAreDeleted() {
        sendCode(email);
        clock.advance(Duration.ofHours(24).plusSeconds(1));

        int deleted = verification.deleteOldCodes();

        assertThat(deleted).isPositive();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from email_verification where email = ?",
                                Integer.class,
                                email))
                .isZero();
    }

    @Test
    void youngerCodesAreKept() {
        sendCode(email);
        clock.advance(Duration.ofHours(23));

        verification.deleteOldCodes();

        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from email_verification where email = ?",
                                Integer.class,
                                email))
                .isOne();
    }
}
