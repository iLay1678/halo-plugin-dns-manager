package top.ilay.dns;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import static top.ilay.dns.Models.*;
abstract class ProviderSupport implements DnsProvider {
    static final ObjectMapper JSON = new ObjectMapper();
    final DnsTransport http;
    ProviderSupport(DnsTransport http) { this.http=http; }
    static String json(Object data) {
        try {return JSON.writeValueAsString(data);} catch(Exception e) {throw new IllegalArgumentException("无法编码记录");}
    }
    static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+","%20").replace("*","%2A").replace("%7E","~");
    }
    static String query(Map<String,String> query) {
        return new TreeMap<>(query).entrySet().stream().map(e -> enc(e.getKey())+"="+enc(e.getValue())).collect(Collectors.joining("&"));
    }
    static List<JsonNode> array(JsonNode root, String field) {
        JsonNode array=root.path(field);
        if(!array.isArray()) throw new DnsTransport.Failure(502);
        var items=new java.util.ArrayList<JsonNode>();
        array.forEach(items::add);
        return items;
    }
    static String id(JsonNode node) { return DnsValidation.id(node.path("id").asText()); }
    static Zone zone(JsonNode z) { return new Zone(id(z),DnsValidation.stripDot(z.path("name").asText()),z.path("status").asText("")); }
    Zone findZone(Account account,String zoneId) {
        DnsValidation.id(zoneId);
        return zones(account).stream().filter(z -> z.id().equals(zoneId)).findFirst().orElseThrow(() -> new IllegalArgumentException("未找到此账户下的域名"));
    }
}
