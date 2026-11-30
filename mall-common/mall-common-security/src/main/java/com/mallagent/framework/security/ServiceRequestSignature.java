package com.mallagent.framework.security;
import java.security.MessageDigest;
import java.util.HexFormat;
public final class ServiceRequestSignature {
    private ServiceRequestSignature() {}
    public static String bodyHash(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(body == null ? new byte[0] : body));
        } catch (Exception ex) { throw new IllegalStateException("SHA-256 unavailable", ex); }
    }
}
