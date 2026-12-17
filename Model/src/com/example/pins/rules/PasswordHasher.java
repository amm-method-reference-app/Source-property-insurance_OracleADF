package com.example.pins.rules;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PBKDF2WithHmacSHA1 (available in JDK 7/8). Per-user random salt, stored beside the hash. */
public final class PasswordHasher {
    public static final int DEFAULT_ITERATIONS = 10000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() { }

    public static String newSalt() {
        byte[] s = new byte[16];
        RANDOM.nextBytes(s);
        return toHex(s);
    }

    public static String hash(char[] password, String saltHex, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, fromHex(saltHex), iterations, 256);
            return toHex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        }
    }

    /** Verifies against the STORED salt; never generates a new salt. */
    public static boolean verify(char[] password, String saltHex, int iterations, String expectedHashHex) {
        if (saltHex == null || expectedHashHex == null) { return false; }
        String actual = hash(password, saltHex, iterations);
        int diff = actual.length() ^ expectedHashHex.length();
        for (int i = 0; i < Math.min(actual.length(), expectedHashHex.length()); i++) { diff |= actual.charAt(i) ^ expectedHashHex.charAt(i); }
        return diff == 0;
    }

    public static void requireStrong(char[] password) {
        if (password == null || password.length < 10) { throw new ValidationException("Password must be at least 10 characters"); }
        boolean digit = false, letter = false;
        for (char c : password) { digit |= Character.isDigit(c); letter |= Character.isLetter(c); }
        if (!digit || !letter) { throw new ValidationException("Password must contain letters and digits"); }
    }

    static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) { sb.append(String.format("%02x", x & 0xff)); }
        return sb.toString();
    }

    static byte[] fromHex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) { out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); }
        return out;
    }
}
