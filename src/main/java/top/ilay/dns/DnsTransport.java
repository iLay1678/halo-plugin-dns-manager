package top.ilay.dns;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

interface DnsTransport {
    JsonNode send(String method, URI uri, Map<String,String> headers, String body);
    class Failure extends RuntimeException {
        final int status;
        Failure(int status) { super("DNS 服务商请求失败（HTTP " + status + "）"); this.status = status; }
    }
    @Component
    class Http implements DnsTransport {
        private static final ObjectMapper JSON = new ObjectMapper();
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();
        static boolean allowedEndpoint(URI uri) {
            return "https".equals(uri.getScheme()) && uri.getUserInfo()==null && uri.getPort()==-1
                && uri.getHost()!=null && java.util.Set.of(
                    "api.cloudflare.com",
                    "dns.cn-north-4.myhuaweicloud.com",
                    "dns.ap-southeast-3.myhuaweicloud.com",
                    "alidns.aliyuncs.com",
                    "dnspod.tencentcloudapi.com"
                ).contains(uri.getHost());
        }
        public JsonNode send(String method, URI uri, Map<String,String> headers, String body) {
            // Exact, fixed service endpoints; credentials cannot be routed to arbitrary hosts.
            if (!allowedEndpoint(uri))
                throw new IllegalArgumentException("不允许的 DNS API 地址");
            try {
                var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(18));
                headers.forEach(req::header);
                var response = client.send(req.method(method, body.isEmpty() ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode()<200 || response.statusCode()>=300) throw new Failure(response.statusCode());
                byte[] bytes = response.body();
                if (bytes.length>8*1024*1024) throw new Failure(502);
                return bytes.length==0 ? JSON.createObjectNode() : JSON.readTree(bytes);
            } catch(Failure f) { throw f; }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new Failure(504); }
            catch(Exception e) { throw new Failure(502); }
        }
    }
}
