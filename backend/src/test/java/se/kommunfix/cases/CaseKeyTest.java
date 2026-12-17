package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The case key: long, random, URL-safe; only its SHA-256 is ever stored (docs/security.md §4). */
class CaseKeyTest {

    @Test
    void aKeyIs256RandomBitsInUrlSafeBase64() {
        String key = CaseKey.generate();

        assertThat(key).hasSize(43).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void everyKeyIsDifferent() {
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            keys.add(CaseKey.generate());
        }

        assertThat(keys).hasSize(1000);
    }

    @Test
    void theHashIs32BytesAndNotTheKey() {
        String key = CaseKey.generate();

        byte[] hash = CaseKey.hash(key);

        assertThat(hash).hasSize(32);
        assertThat(new String(hash, java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain(key);
        assertThat(CaseKey.hash(key)).isEqualTo(hash);
    }

    @Test
    void onlyTheRightKeyMatches() {
        String key = CaseKey.generate();
        byte[] hash = CaseKey.hash(key);

        assertThat(CaseKey.matches(key, hash)).isTrue();
        assertThat(CaseKey.matches(CaseKey.generate(), hash)).isFalse();
        assertThat(CaseKey.matches(key.substring(1), hash)).isFalse();
        assertThat(CaseKey.matches("", hash)).isFalse();
        assertThat(CaseKey.matches(null, hash)).isFalse();
        assertThat(CaseKey.matches(key, null)).isFalse();
    }
}
