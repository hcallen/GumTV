package app.gumtv;

import static org.junit.Assert.*;

import org.junit.Test;

import java.math.BigInteger;
import java.security.GeneralSecurityException;

/** The message below was made by the page's own JavaScript (assets/signin.html) for this TV key. */
public class LanCryptoTest {
    private static final String PUB = "14b59841165c673c08515075a7983ef5dd813116fb861f91478f8799cf7d4853eaf03c6fbb95240d49306664f97a807aa9449d09a236eccff0fdb375b0c816f574d5504276648177454e22aee1dbe7b3e9182a3d1ffae9e3c6dfc0bb16fe4f980318111914c080e5a49265d63df0ff0b0aa5ae91a87e8038db21783ccca5297c529af3ea0ee3e018bbe92b1d9f5bd2a7a1c89c29b9124f16fef6fe38af4d4b5ab0ed98aa4e2e0a3e6748a704f77bf35d09e6a32ea2873573d115f6e95a0ae06ed5c7f597fd4d4dd310bf3b1701e471e1284ea098c3f59633d22e11d46b35ff6a6d39ca42da5f79791536abb88135e7d49232abc7de7b2214f8c0c42cca0415ea";
    private static final String DATA = "0da78449d99a568f02ee25ccde8637e7a3ad41461a019f308949f7a1c2944189d428391e3cb392f51855f1b46ac383c9233b62aab7a2474c3369a81844";
    private static final String SEAL = "15009f21d4020d8e68a2ec46d2f12a8d3e88fed088f10d05f916642e55851f91";

    private static LanCrypto tv() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 32; i++) s.append("a1");
        return new LanCrypto(new BigInteger(s.toString(), 16));
    }

    @Test
    public void readsWhatThePageSends() throws Exception {
        assertEquals("{\"email\":\"a@example.com\",\"password\":\"p\u00e4ss \\\"w\\\" 1234567890\"}", tv().open(PUB, DATA, SEAL));
    }

    @Test
    public void refusesChangedMessagesAndWeakKeys() {
        String changed = (DATA.charAt(0) == '0' ? '1' : '0') + DATA.substring(1);
        assertThrows(GeneralSecurityException.class, () -> tv().open(PUB, changed, SEAL));
        assertThrows(GeneralSecurityException.class, () -> new LanCrypto().open(PUB, DATA, SEAL));
        assertThrows(GeneralSecurityException.class, () -> tv().open("1", DATA, SEAL));
        assertThrows(GeneralSecurityException.class, () -> tv().open("xyz", DATA, SEAL));
    }
}
