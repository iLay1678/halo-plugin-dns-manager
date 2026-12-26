package top.ilay.dns;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class HuaweiSigner {
    private static final String ALGORITHM = "SDK-HMAC-SHA256";
    private static final String SIGNED="content-type;host;x-sdk-date";
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    static String hash(String content) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e) {throw new IllegalStateException("签名失败");}
    }
    static String canonical(String method,URI uri,String date,String body) {
        // Paths and queries built from validated IDs and RFC3986-encoded sorted parameters.
        String path=uri.getRawPath();
        if(!path.endsWith("/")) path+="/";
        String query=uri.getRawQuery()==null?"":uri.getRawQuery();
        return method+"\n"+path+"\n"+query+"\ncontent-type:application/json\nhost:"+uri.getHost()
            +"\nx-sdk-date:"+date+"\n\n"+SIGNED+"\n"+hash(body);
    }
    static Map<String,String> sign(String method, URI uri, String ak,String sk, String body,Instant now) {
        String date=DATE.format(now);
        String toSign=ALGORITHM+"\n"+date+"\n"+hash(canonical(method,uri,date,body));
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(sk.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            String signature=HexFormat.of().formatHex(mac.doFinal(toSign.getBytes(StandardCharsets.UTF_8)));
            // Host comes from the final HTTPS URI; Java HttpClient sends it itself.
            return Map.of("Content-Type","application/json","X-Sdk-Date",date,
                "Authorization",ALGORITHM+" Access="+ak+", SignedHeaders="+SIGNED+", Signature="+signature);
        } catch(Exception e) { throw new IllegalStateException("华为云签名失败"); }
    }
}
