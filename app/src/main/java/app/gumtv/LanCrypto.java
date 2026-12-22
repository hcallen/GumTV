package app.gumtv;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keeps what's typed on the phone page unreadable to others listening on the same home network. (It can't stop one that
 * changes the page on its way to the phone.) Browsers offer no encryption of
 * their own on plain-HTTP pages like this one, so the page agrees a one-time key with the TV (Diffie-Hellman,
 * RFC 3526 group 14) and uses HMAC-SHA256 to encrypt and seal the message. The other half is in assets/signin.html.
 */
final class LanCrypto {
    static final String P_HEX = "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DD"
            + "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED"
            + "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F"
            + "83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B"
            + "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA0510"
            + "15728E5A8AACAA68FFFFFFFFFFFFFFFF";
    private static final BigInteger P = new BigInteger(P_HEX, 16);
    private final BigInteger secret;

    LanCrypto() {
        this(new BigInteger(256, new SecureRandom()).setBit(255));
    }

    LanCrypto(BigInteger secret) {
        this.secret = secret;
    }

    String publicHex() {
        return BigInteger.valueOf(2).modPow(secret, P).toString(16);
    }

    String open(String theirPublic, String cipher, String seal) throws GeneralSecurityException {
        BigInteger pub;
        byte[] data, sealed;
        try {
            pub = new BigInteger(theirPublic, 16);
            data = unhex(cipher);
            sealed = unhex(seal);
        } catch (RuntimeException e) {
            throw new GeneralSecurityException("Unreadable message");
        }
        if (pub.compareTo(BigInteger.ONE) <= 0 || pub.compareTo(P.subtract(BigInteger.ONE)) >= 0) throw new GeneralSecurityException("Bad key");
        byte[] raw = pub.modPow(secret, P).toByteArray(), shared = new byte[256];
        int n = Math.min(raw.length, 256); // toByteArray may add a sign byte, or be shorter
        System.arraycopy(raw, raw.length - n, shared, 256 - n, n);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(shared), "HmacSHA256"));
        mac.update((byte) 2);
        if (!MessageDigest.isEqual(mac.doFinal(data), sealed)) throw new GeneralSecurityException("Message was changed on the way");
        for (int i = 0; i < data.length; i += 32) {
            byte[] pad = mac.doFinal(new byte[]{1, (byte) (i / 32 >> 8), (byte) (i / 32)});
            for (int j = 0; j < 32 && i + j < data.length; j++) data[i + j] ^= pad[j];
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
}
