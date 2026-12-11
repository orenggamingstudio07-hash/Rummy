package com.rummy.engine.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Cryptographic SHA-256 commit-reveal proof for initial shuffled deck integrity.
 *
 * <p>At deal start, the engine publishes {@code deckCommitHash = SHA-256(salt + ":" + deckOrder)}.
 * Only after the deal completes are {@code salt} and {@code initialDeckOrder} revealed so
 * players or auditors can verify that no card in the deck was reordered mid-hand.
 */
public final class ProvablyFairProof {

    private static final HexFormat HEX = HexFormat.of();

    private ProvablyFairProof() {
    }

    /** Encodes a list of card instances as a canonical comma-separated list of instance IDs. */
    public static String serializeOrder(List<CardInstance> cards) {
        if (cards == null || cards.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(cards.size() * 8);
        for (int i = 0; i < cards.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(cards.get(i).getInstanceId());
        }
        return sb.toString();
    }

    /** Encodes an ordered list of card instance IDs into canonical proof payload form. */
    public static String serializeOrderIds(List<String> cardInstanceIds) {
        if (cardInstanceIds == null || cardInstanceIds.isEmpty()) {
            return "";
        }
        return String.join(",", cardInstanceIds);
    }

    /** Computes lowercase hex {@code SHA-256(salt + ":" + serializedOrder)}. */
    public static String commit(String salt, List<CardInstance> shuffledDeck) {
        return commitSerialized(salt, serializeOrder(shuffledDeck));
    }

    /** Computes lowercase hex {@code SHA-256(salt + ":" + serializedDeckOrder)}. */
    public static String commitSerialized(String salt, String serializedDeckOrder) {
        if (salt == null || salt.isBlank() || serializedDeckOrder == null) {
            throw new IllegalArgumentException("salt and serializedDeckOrder must be non-empty");
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] payload = (salt + ":" + serializedDeckOrder).getBytes(StandardCharsets.UTF_8);
            return HEX.formatHex(md.digest(payload));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Verifies a revealed initial deck order and salt against the pre-deal SHA-256 commitment. */
    public static boolean verify(String serializedDeckOrder, String salt, String expectedCommitHash) {
        if (serializedDeckOrder == null || salt == null || expectedCommitHash == null
                || expectedCommitHash.isBlank()) {
            return false;
        }
        String computed = commitSerialized(salt, serializedDeckOrder);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.US_ASCII),
                expectedCommitHash.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII)
        );
    }

    /** Verifies a revealed list of card instance IDs and salt against the pre-deal commitment. */
    public static boolean verifyIds(List<String> initialDeckOrderIds, String salt, String expectedCommitHash) {
        if (initialDeckOrderIds == null) {
            return false;
        }
        return verify(serializeOrderIds(initialDeckOrderIds), salt, expectedCommitHash);
    }
}
