package com.yubi.bondpricing.engine;

import com.yubi.bondpricing.pricing.PricingResult;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Computes deterministic SHA-256 digest over PricingResult[] using exact IEEE-754 bit representations
 * to prove bit-exact single-thread vs. multi-thread concurrency determinism.
 */
public final class ResultHasher {
    private ResultHasher() {}

    public static String sha256(PricingResult[] results) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            ByteBuffer buf = ByteBuffer.allocate(16 * 8 + 8);
            for (PricingResult r : results) {
                md.update(r.bondId().getBytes(StandardCharsets.UTF_8));
                buf.clear();
                buf.putInt(r.valuationDay());
                buf.putInt(r.cashFlowCount());
                buf.putDouble(r.dirtyPricePer100());
                buf.putDouble(r.cleanPricePer100());
                buf.putDouble(r.accruedInterestPer100());
                buf.putDouble(r.ytm());
                buf.putDouble(r.yieldToWorst());
                buf.putDouble(r.zSpreadBps());
                buf.putDouble(r.gSpreadBps());
                buf.putDouble(r.macaulayDuration());
                buf.putDouble(r.modifiedDuration());
                buf.putDouble(r.effectiveDuration());
                buf.putDouble(r.convexity());
                buf.putDouble(r.dv01());
                buf.flip();
                md.update(buf);
                for (double krd : r.keyRateDurations()) {
                    ByteBuffer kb = ByteBuffer.allocate(8);
                    kb.putDouble(krd);
                    md.update(kb.array());
                }
            }
            byte[] digest = md.digest();
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
