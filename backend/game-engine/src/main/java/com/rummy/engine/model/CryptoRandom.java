package com.rummy.engine.model;

import java.security.DrbgParameters;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared thread-safe Cryptographically Secure PRNG provider backed by Java's NIST SP 800-90A
 * DRBG (when available) with prediction resistance and periodic automatic reseeding.
 */
public final class CryptoRandom {

    static final long RESEED_EVERY_OPS = 256L;
    static final long RESEED_INTERVAL_MS = 60_000L;

    private static final SecureRandom SHARED = createDrbgSecureRandom();
    private static final AtomicLong OP_COUNT = new AtomicLong(0L);
    private static final AtomicLong LAST_RESEED_AT_MS = new AtomicLong(System.currentTimeMillis());
    private static final AtomicBoolean RESEED_IN_PROGRESS = new AtomicBoolean(false);
    private static final HexFormat HEX = HexFormat.of();

    private CryptoRandom() {
    }

    private static SecureRandom createDrbgSecureRandom() {
        try {
            // Use RESEED_ONLY (Hash/HMAC_DRBG with explicit periodic reseed) so every nextInt() does not stall on OS entropy.
            return SecureRandom.getInstance(
                    "DRBG",
                    DrbgParameters.instantiation(256, DrbgParameters.Capability.RESEED_ONLY, null)
            );
        } catch (NoSuchAlgorithmException | UnsupportedOperationException | IllegalArgumentException ignored) {
            try {
                return SecureRandom.getInstance("DRBG");
            } catch (NoSuchAlgorithmException ignored2) {
                try {
                    return SecureRandom.getInstanceStrong();
                } catch (NoSuchAlgorithmException ignored3) {
                    return new SecureRandom();
                }
            }
        }
    }

    /** Returns the shared thread-safe CSPRNG instance. */
    public static SecureRandom instance() {
        return SHARED;
    }

    /** Name of the active {@link SecureRandom} algorithm (e.g. {@code DRBG}). */
    public static String algorithmName() {
        return SHARED.getAlgorithm();
    }

    /**
     * Periodically reseeds the shared CSPRNG from OS entropy.
     * Caller-supplied deterministic {@link SecureRandom} instances (used in benchmarks/tests)
     * are left untouched so reproducible tests stay deterministic.
     */
    public static void maybeReseed(SecureRandom rng) {
        if (rng != SHARED) {
            return;
        }
        long ops = OP_COUNT.incrementAndGet();
        long now = System.currentTimeMillis();
        long last = LAST_RESEED_AT_MS.get();
        if ((ops % RESEED_EVERY_OPS == 0L || now - last >= RESEED_INTERVAL_MS)
                && RESEED_IN_PROGRESS.compareAndSet(false, true)) {
            try {
                try {
                    SHARED.reseed();
                } catch (UnsupportedOperationException e) {
                    SHARED.setSeed(SHARED.generateSeed(32));
                }
                LAST_RESEED_AT_MS.set(System.currentTimeMillis());
            } finally {
                RESEED_IN_PROGRESS.set(false);
            }
        }
    }

    /** Generates {@code numBytes} cryptographically random bytes encoded as lowercase hex. */
    public static String randomHex(int numBytes) {
        if (numBytes < 1) {
            throw new IllegalArgumentException("numBytes must be positive");
        }
        maybeReseed(SHARED);
        byte[] bytes = new byte[numBytes];
        SHARED.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }
}
