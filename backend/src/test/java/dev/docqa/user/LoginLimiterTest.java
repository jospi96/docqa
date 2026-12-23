package dev.docqa.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class LoginLimiterTest {

	private static final class TestClock extends Clock {

		private Instant now = Instant.parse("2026-01-01T00:00:00Z");

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}

	private final TestClock clock = new TestClock();
	private final LoginLimiter limiter = new LoginLimiter(clock);

	private void fail(String address, int times) {
		for (int i = 0; i < times; i++) {
			limiter.failed(address);
		}
	}

	@Test
	void bloccaSoloLIndirizzoCheSbagliaTroppo() {
		fail("1.1.1.1", LoginLimiter.MAX_FAILURES - 1);
		assertThat(limiter.isBlocked("1.1.1.1")).isFalse();
		fail("1.1.1.1", 1);
		assertThat(limiter.isBlocked("1.1.1.1")).isTrue();
		assertThat(limiter.isBlocked("2.2.2.2")).isFalse();
	}

	@Test
	void ilBloccoScadeERicominciaDaZero() {
		fail("1.1.1.1", LoginLimiter.MAX_FAILURES);
		clock.now = clock.now.plus(LoginLimiter.WINDOW);
		assertThat(limiter.isBlocked("1.1.1.1")).isFalse();
		fail("1.1.1.1", 1);
		assertThat(limiter.isBlocked("1.1.1.1")).isFalse();
	}

	@Test
	void unAccessoRiuscitoAzzeraIlConteggio() {
		fail("1.1.1.1", LoginLimiter.MAX_FAILURES - 1);
		limiter.succeeded("1.1.1.1");
		fail("1.1.1.1", 1);
		assertThat(limiter.isBlocked("1.1.1.1")).isFalse();
	}
}
