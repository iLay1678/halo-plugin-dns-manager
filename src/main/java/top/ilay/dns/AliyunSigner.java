package top.ilay.dns;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Alibaba Cloud OpenAPI V3 ACS3-HMAC-SHA256, RPC requests with an empty body. */
final class AliyunSigner {
    private static final String ALGORITHM = "ACS3-HMAC-SHA256";

    private AliyunSigner() {}

    static Map<String, String> sign(String method, URI uri, String action, String version,
                                    String accessKey, String secretKey, Instant now, String nonce) {
        var signed = new TreeMap<String, String>();
        signed.put("host", uri.getHost());
        signed.put("x-acs-action", action);
        signed.put("x-acs-version", version);
        signed.put("x-acs-content-sha256", hash(""));
        signed.put("x-acs-date", now.truncatedTo(ChronoUnit.SECONDS).toString());
        signed.put("x-acs-signature-nonce", nonce);
        String names = String.join(";", signed.keySet());
        String canonicalHeaders = signed.entrySet().stream()
            .map(e -> e.getKey() + ":" + e.getValue().strip() + "\n")
            .collect(Collectors.joining());
        String canonical = method + "\n/\n" + (uri.getRawQuery() == null ? "" : uri.getRawQuery())
            + "\n" + canonicalHeaders + "\n" + names + "\n" + signed.get("x-acs-content-sha256");
        String signature = hmac(secretKey, ALGORITHM + "\n" + hash(canonical));
        var headers = new LinkedHashMap<>(signed);
        // Java HttpClient supplies Host automatically; it is still included in the signature.
        headers.remove("host");
        headers.put("Authorization", ALGORITHM + " Credential=" + accessKey
            + ",SignedHeaders=" + names + ",Signature=" + signature);
        headers.put("Accept", "application/json");
        return headers;
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("无法生成阿里云 API 签名");
        }
    }

    private static String hmac(String secret, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("无法生成阿里云 API 签名");
        }
    }
}
