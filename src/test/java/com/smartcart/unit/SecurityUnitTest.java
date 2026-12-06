package com.smartcart.unit;

import com.smartcart.security.LoginAttemptService;
import com.smartcart.security.PasswordService;
import com.smartcart.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZoneId;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.*;

class SecurityUnitTest {

    private final PasswordService passwords = new PasswordService();

    @Test
    void bcryptHashesAreSaltedAndVerify() {
        String a = passwords.hash("Secret123");
        String b = passwords.hash("Secret123");
        assertThat(a).isNotEqualTo(b).startsWith("$2");
        assertThat(passwords.matches("Secret123", a)).isTrue();
        assertThat(passwords.matches("secret123", a)).isFalse();
        assertThat(passwords.isLegacy(a)).isFalse();
    }

    @Test
    void legacySha256HashesStillLogInSoTheyCanBeUpgraded() throws Exception {
        String legacy = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest("oldpass1".getBytes(StandardCharsets.UTF_8)));
        assertThat(passwords.isLegacy(legacy)).isTrue();
        assertThat(passwords.matches("oldpass1", legacy)).isTrue();
        assertThat(passwords.matches("wrong", legacy)).isFalse();
    }

    @Test
    void weakPasswordsAreRejected() {
        assertThat(passwords.validateStrength("abc1")).contains("at least 8");
        assertThat(passwords.validateStrength("abcdefgh")).contains("letter and one number");
        assertThat(passwords.validateStrength("12345678")).contains("letter and one number");
        assertThat(passwords.validateStrength("a1".repeat(40))).contains("at most 72");
        assertThat(passwords.validateStrength("Demo@12345")).isNull();
    }

    @Test
    void fifthFailureLocksTheEmailForTheWindow() {
        MutableClock clock = new MutableClock(ZoneId.systemDefault());
        LoginAttemptService attempts = new LoginAttemptService(clock, 5, 20, 15);
        for (int i = 0; i < 4; i++) attempts.recordFailure("a@x.com", "1.1.1.1");
        assertThat(attempts.secondsUntilAllowed("a@x.com", "1.1.1.1")).isZero();

        attempts.recordFailure("a@x.com", "1.1.1.1");
        long wait = attempts.secondsUntilAllowed("a@x.com", "1.1.1.1");
        assertThat(wait).isBetween(890L, 900L);
        assertThat(attempts.secondsUntilAllowed("other@x.com", "2.2.2.2")).isZero();

        clock.advance(Duration.ofMinutes(16));
        assertThat(attempts.secondsUntilAllowed("a@x.com", "1.1.1.1")).isZero();
    }

    @Test
    void oneIpCannotSprayManyAccounts() {
        LoginAttemptService attempts = new LoginAttemptService(new MutableClock(ZoneId.systemDefault()), 5, 20, 15);
        for (int i = 0; i < 20; i++) attempts.recordFailure("victim" + i + "@x.com", "6.6.6.6");
        assertThat(attempts.secondsUntilAllowed("fresh@x.com", "6.6.6.6")).isPositive();
        assertThat(attempts.secondsUntilAllowed("fresh@x.com", "7.7.7.7")).isZero();
    }

    @Test
    void successClearsTheAccountCounter() {
        LoginAttemptService attempts = new LoginAttemptService(new MutableClock(ZoneId.systemDefault()), 5, 20, 15);
        for (int i = 0; i < 4; i++) attempts.recordFailure("b@x.com", "1.1.1.1");
        attempts.recordSuccess("b@x.com");
        attempts.recordFailure("b@x.com", "1.1.1.1");
        assertThat(attempts.secondsUntilAllowed("b@x.com", "1.1.1.1")).isZero();
    }
}
