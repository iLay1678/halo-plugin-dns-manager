package top.ilay.dns;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static top.ilay.dns.Models.*;
import static top.ilay.dns.DnsValidation.*;

@Component
public class HuaweiProvider extends ProviderSupport {
    public HuaweiProvider(DnsTransport http) { super(http); }
    public ProviderInfo info() {return new ProviderInfo("huaweicloud","华为云 DNS",true,false,TYPES,"Access Key","Secret Key","cn-north-4",true,
        List.of(new RegionOption("cn-north-4","中国站（北京四）"),
            new RegionOption("ap-southeast-3","国际站（新加坡）")));}
    static String publicRegion(String s) {
        if (s == null || s.isBlank()) return "cn-north-4";
        if ("cn-north-4".equals(s) || "ap-southeast-3".equals(s)) return s;
        throw new IllegalArgumentException("华为云公网 DNS 仅支持中国站（北京四）或国际站（新加坡），请编辑账户选择站点");
    }
    public void validate(Account a) {publicRegion(a.region());credential(a.accessKey(),"Access Key");credential(a.secretKey(),"Secret Key");}
    JsonNode api(Account a,String method,String path,Map<String,String> params,Object body) {
        String endpoint="https://dns."+publicRegion(a.region())+".myhuaweicloud.com";
        URI uri=URI.create(endpoint+path+(params.isEmpty()?"":"?"+query(params)));
        String payload=body==null?"":json(body);
        return http.send(method,uri,HuaweiSigner.sign(method,uri,a.accessKey(),a.secretKey(),payload,Instant.now()),payload);
    }
    private List<JsonNode> list(Account a,String path,String field,Map<String,String> query) {
        List<JsonNode> items=new ArrayList<>(); Set<String> seen=new HashSet<>(); int offset=0;
        for(int p=0;p<50;p++) {
            var params=new HashMap<>(query);params.put("limit","100");params.put("offset",String.valueOf(offset));
            var root=api(a,"GET",path,params,null);
            var rows=array(root,field);
            int added=0; for(var n:rows) if(seen.add(id(n))) {items.add(n);added++;}
            offset+=rows.size();
            var total=root.path("metadata").path("total_count");
            if (rows.isEmpty() || (total.isIntegralNumber() && offset>=total.asInt()) || (!total.isIntegralNumber() && rows.size()<100)) return items;
            if(added==0) throw new DnsTransport.Failure(502);
        }
        throw new IllegalArgumentException("资源超过 5000 条，请缩小授权范围");
    }
    public List<Zone> zones(Account a) {return list(a,"/v2/zones","zones",Map.of("type","public")).stream().map(ProviderSupport::zone).toList();}
    private String path(String z) {return "/v2.1/zones/"+DnsValidation.id(z)+"/recordsets";}
    public List<DnsRecord> records(Account a,String z) {
        var zone=findZone(a,z);
        return list(a,path(z),"recordsets",Map.of()).stream().map(n->record(n,zone.name())).toList();
    }
    private DnsRecord record(JsonNode n,String zone) {
        String type=n.path("type").asText(), name=n.path("name").asText(),line=n.path("line").asText("default_view");
        String status=n.path("status").asText("");
        List<String> values=new ArrayList<>();
        if(n.path("records").isArray()) n.path("records").forEach(v->values.add(v.asText()));
        var alias=n.path("alias_target");
        boolean hasAlias=alias.isObject() && (!alias.path("resource_domain_name").asText("").isBlank() || !alias.path("resource_type").asText("").isBlank());
        if(hasAlias) { values.clear(); values.add(alias.path("resource_domain_name").asText()); }
        boolean editable=TYPES.contains(type) && notSystem(n, name, zone,type) && !hasAlias && !values.isEmpty()
            && "ACTIVE".equals(status) && (line.isEmpty() || "default_view".equals(line))
            && n.path("health_check_id").asText("").isEmpty();
        return new DnsRecord(id(n),stripDot(name),type,n.path("ttl").asInt(300),values,null,status,n.path("description").asText(""),line,editable,
            HuaweiSigner.hash(json(List.of(id(n),name,type,n.path("ttl").asInt(),values,status,n.path("description").asText(""),line,
              n.path("updated_at").asText(""),n.path("weight").asInt(1),editable))));
    }
    private boolean notSystem(JsonNode n,String name,String zone,String type) {
        return !n.path("default").asBoolean(false) && !(type.equals("NS") && stripDot(name).equalsIgnoreCase(stripDot(zone)));
    }
    static String formatValue(String type,String value) {
        return switch(type) {
            case "NS","CNAME" -> stripDot(value)+".";
            case "MX" -> stripDot(value)+".";
            case "TXT" -> value.startsWith("\"") && value.endsWith("\"") ? value
                : "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";
            default -> value;
        };
    }
    private Map<String,Object> body(RecordInput in,boolean creating) {
        Map<String,Object> b=new LinkedHashMap<>();
        b.put("name",stripDot(in.name())+"."); b.put("type",in.type());b.put("ttl",in.ttl());
        b.put("records",in.values().stream().map(v->formatValue(in.type(),v)).toList()); b.put("description",in.comment());
        if(creating) {b.put("line","default_view");b.put("weight",1);}
        return b;
    }
    public DnsRecord create(Account a,String z,RecordInput input) {
        var zone=findZone(a,z); var in=DnsValidation.validate(input,zone.name(),true,false);
        return record(api(a,"POST",path(z),Map.of(),body(in,true)),zone.name());
    }
    public DnsRecord update(Account a,String z,String rid,RecordInput input) {
        var zone=findZone(a,z);String path=path(z)+"/"+DnsValidation.id(rid);
        var old=record(api(a,"GET",path,Map.of(),null),zone.name());checkRevision(old,input.revision());
        var in=DnsValidation.validate(input,zone.name(),true,false);
        if(!old.type().equals(in.type())) throw new IllegalArgumentException("请新建记录，不支持直接变更记录类型");
        return record(api(a,"PUT",path,Map.of(),body(in,false)),zone.name());
    }
    public void delete(Account a,String z,String rid,String revision) {
        var zone=findZone(a,z);String path=path(z)+"/"+DnsValidation.id(rid);
        checkRevision(record(api(a,"GET",path,Map.of(),null),zone.name()),revision);
        api(a,"DELETE",path,Map.of(),null);
    }
}
