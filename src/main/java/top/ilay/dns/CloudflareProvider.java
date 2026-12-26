package top.ilay.dns;
import java.net.URI;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static top.ilay.dns.Models.*;
import static top.ilay.dns.DnsValidation.*;

@Component
public class CloudflareProvider extends ProviderSupport {
    public CloudflareProvider(DnsTransport http) { super(http); }
    public ProviderInfo info() { return new ProviderInfo("cloudflare","Cloudflare",false,true,TYPES,"","API Token",""); }
    public void validate(Account a) { credential(a.secretKey(),"API Token"); }
    JsonNode api(Account a,String method,String path,Map<String,String> params, Object body) {
        var uri=URI.create("https://api.cloudflare.com/client/v4"+path+(params.isEmpty()?"":"?"+query(params)));
        var root=http.send(method,uri,Map.of("Authorization","Bearer "+a.secretKey(),"Content-Type","application/json"),body==null?"":json(body));
        if (!root.path("success").asBoolean(false)) throw new DnsTransport.Failure(502);
        return root;
    }
    private List<JsonNode> list(Account a,String path) {
        List<JsonNode> items = new ArrayList<>(); Set<String> seen=new HashSet<>();
        for(int p=1;p<=100;p++) {
            var root=api(a,"GET",path,Map.of("page",String.valueOf(p),"per_page","50"),null);
            var rows=array(root,"result");
            for(var row:rows) if(seen.add(id(row))) items.add(row);
            if (root.path("result_info").path("total_pages").isIntegralNumber()) {
                if(p>=root.path("result_info").path("total_pages").asInt()) return items;
            } else if(rows.size()<50) return items;
            if(rows.isEmpty()) return items;
        }
        throw new IllegalArgumentException("资源超过 5000 条，请缩小云端令牌授权范围");
    }
    public List<Zone> zones(Account a) { return list(a,"/zones").stream().map(ProviderSupport::zone).toList(); }
    private String path(String z) { return "/zones/"+DnsValidation.id(z)+"/dns_records"; }
    public List<DnsRecord> records(Account a,String z) {
        var zone=findZone(a,z);
        return list(a,path(z)).stream().map(n->record(n,zone.name())).toList();
    }
    private DnsRecord record(JsonNode n,String zone) {
        var type=n.path("type").asText();
        var name=n.path("name").asText();
        var value=n.path("content").asText(n.path("data").toString());
        if(type.equals("MX")) value=n.path("priority").asInt()+" "+value;
        boolean editable=TYPES.contains(type) && !(type.equals("NS") && stripDot(name).equalsIgnoreCase(stripDot(zone)))
            && !n.path("meta").path("auto_added").asBoolean(false);
        return new DnsRecord(id(n),name,type,n.path("ttl").asInt(1),List.of(value),n.path("proxied").asBoolean(false),
          "",n.path("comment").asText(""),"",editable,HuaweiSigner.hash(json(List.of(id(n),name,type,n.path("ttl").asInt(1),value,n.path("proxied").asBoolean(false),n.path("comment").asText(""),n.path("modified_on").asText(""),editable))));
    }
    private Map<String,Object> body(RecordInput in) {
        Map<String,Object> b=new LinkedHashMap<>();
        b.put("type",in.type()); b.put("name",in.name()); b.put("ttl",in.ttl());
        String value=in.values().getFirst();
        if(in.type().equals("MX")) {String[] p=value.split(" ",2);b.put("priority",Integer.parseInt(p[0]));value=p[1];}
        b.put("content",value); b.put("comment",in.comment());
        if(PROXY_TYPES.contains(in.type())) b.put("proxied",in.proxied());
        return b;
    }
    public DnsRecord create(Account a,String z,RecordInput input) {
        var zone=findZone(a,z); var in=DnsValidation.validate(input,zone.name(),false,true);
        return record(api(a,"POST",path(z),Map.of(),body(in)).path("result"),zone.name());
    }
    public DnsRecord update(Account a,String z,String rid,RecordInput input) {
        var zone=findZone(a,z); String path=path(z)+"/"+DnsValidation.id(rid);
        var previous=record(api(a,"GET",path,Map.of(),null).path("result"),zone.name());
        checkRevision(previous,input.revision());
        var in=DnsValidation.validate(input,zone.name(),false,true);
        if(!previous.type().equals(in.type())) throw new IllegalArgumentException("请新建记录，不支持直接变更记录类型");
        return record(api(a,"PATCH",path,Map.of(),body(in)).path("result"),zone.name());
    }
    public void delete(Account a,String z,String rid,String revision) {
        var zone=findZone(a,z);String path=path(z)+"/"+DnsValidation.id(rid);
        checkRevision(record(api(a,"GET",path,Map.of(),null).path("result"),zone.name()),revision);
        api(a,"DELETE",path,Map.of(),null);
    }
}
