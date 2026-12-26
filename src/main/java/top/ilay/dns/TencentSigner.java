package top.ilay.dns;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Tencent Cloud API 3.0 TC3-HMAC-SHA256, POST JSON (DNSPod). */
final class TencentSigner {
    private static final String ALGORITHM = "TC3-HMAC-SHA256";
    private static final String SIGNED = "content-type;host;x-tc-action";
    private static final String CONTENT_TYPE = "application/json; charset=utf-8";
    static final String HOST = "dnspod.tencentcloudapi.com";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd").withZone(ZoneOffset.UTC);

    private TencentSigner() {}

    static String hash(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException("腾讯云签名失败"); }
    }
    private static byte[] hmac(byte[] key, String data) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { throw new IllegalStateException("腾讯云签名失败"); }
    }
    static String canonical(String host, String action, String body) {
        return "POST\n/\n\ncontent-type:" + CONTENT_TYPE + "\nhost:" + host
            + "\nx-tc-action:" + action.toLowerCase(Locale.ROOT) + "\n\n" + SIGNED + "\n" + hash(body);
    }
    static String authorization(String service, String host, String action, String secretId, String secretKey,
                                String body, Instant now) {
        String date = DATE.format(now);
        String scope = date + "/" + service + "/tc3_request";
        String toSign = ALGORITHM + "\n" + now.getEpochSecond() + "\n" + scope + "\n"
            + hash(canonical(host, action, body));
        byte[] dateKey = hmac(("TC3" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        byte[] serviceKey = hmac(dateKey, service);
        byte[] signingKey = hmac(serviceKey, "tc3_request");
        String signature = HexFormat.of().formatHex(hmac(signingKey, toSign));
        return ALGORITHM + " Credential=" + secretId + "/" + scope
            + ", SignedHeaders=" + SIGNED + ", Signature=" + signature;
    }
    static Map<String,String> sign(String action, String secretId, String secretKey, String body, Instant now) {
        // Java HttpClient sets the signed Host from the fixed request URI.
        return Map.of("Content-Type", CONTENT_TYPE,
            "X-TC-Action", action, "X-TC-Version", "2021-03-23",
            "X-TC-Timestamp", Long.toString(now.getEpochSecond()),
            "Authorization", authorization("dnspod", HOST, action, secretId, secretKey, body, now));
    }
}
