package top.ilay.dns;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static top.ilay.dns.Models.*;
import static top.ilay.dns.DnsValidation.*;

/** Tencent Cloud DNSPod API 2021-03-23. Only ordinary single-value DNS records are writable. */
@Component
public class TencentProvider extends ProviderSupport {
    private static final URI ENDPOINT = URI.create("https://" + TencentSigner.HOST + "/");
    private static final int PAGE_SIZE = 100;
    private static final int MAX_ITEMS = 5000;

    public TencentProvider(DnsTransport http) { super(http); }
    public ProviderInfo info() {
        return new ProviderInfo("tencentcloud", "腾讯云 DNSPod", false, false, TYPES,
            "SecretId", "SecretKey", "");
    }
    public void validate(Account a) {
        credential(a.accessKey(), "SecretId");
        credential(a.secretKey(), "SecretKey");
        if (a.region()!=null && !a.region().isBlank()) throw new IllegalArgumentException("DNSPod 无需配置区域");
    }

    JsonNode api(Account a, String action, Map<String,Object> body) {
        String payload = json(body);
        JsonNode response = http.send("POST", ENDPOINT,
            TencentSigner.sign(action, a.accessKey(), a.secretKey(), payload, Instant.now()), payload).path("Response");
        if (!response.isObject()) throw new DnsTransport.Failure(502);
        if (response.has("Error")) {
            // Never relay provider error strings, which may contain request data or credentials.
            String code = response.path("Error").path("Code").asText("");
            // An explicitly empty first list is a valid result, not an authorization failure.
            if (Integer.valueOf(0).equals(body.get("Offset"))
                && ("DescribeDomainList".equals(action) && "ResourceNotFound.NoDataOfDomain".equals(code)
                    || "DescribeRecordList".equals(action) && "ResourceNotFound.NoDataOfRecord".equals(code))) {
                var empty=JSON.createObjectNode();
                if ("DescribeDomainList".equals(action)) {
                    empty.putArray("DomainList"); empty.putObject("DomainCountInfo").put("DomainTotal",0);
                } else {
                    empty.putArray("RecordList"); empty.putObject("RecordCountInfo").put("TotalCount",0);
                }
                return empty;
            }
            if (code.startsWith("AuthFailure") || code.startsWith("UnauthorizedOperation")
                || code.startsWith("OperationDenied")) throw new DnsTransport.Failure(403);
            if (code.startsWith("RequestLimitExceeded")) throw new DnsTransport.Failure(429);
            throw new DnsTransport.Failure(502);
        }
        if (!response.path("RequestId").isTextual() || response.path("RequestId").asText().isBlank())
            throw new DnsTransport.Failure(502);
        return response;
    }

    private static long numberId(String value) {
        if (value==null || !value.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException("无效 DNSPod ID");
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("无效 DNSPod ID"); }
    }
    private static String responseId(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() <= 0)
            throw new DnsTransport.Failure(502);
        return Long.toString(value.asLong());
    }

    private List<JsonNode> pages(Account a, String action, Map<String,Object> base,
                                 String itemsField, String countField, String totalField, String idField) {
        var result = new ArrayList<JsonNode>();
        var seen = new HashSet<String>();
        int total = -1;
        for (int offset=0; offset<=MAX_ITEMS;) {
            var params = new LinkedHashMap<>(base);
            params.put("Offset", offset);
            params.put("Limit", PAGE_SIZE);
            var root = api(a, action, params);
            var count = root.path(countField).path(totalField);
            if (!count.isIntegralNumber() || !count.canConvertToInt() || count.asInt() < 0)
                throw new DnsTransport.Failure(502);
            if (count.asInt()>MAX_ITEMS) throw new IllegalArgumentException("资源超过 5000 条，请缩小授权范围");
            if (total>=0 && total!=count.asInt())
                throw new DnsConflict("DNSPod 列表已变化，请刷新后重试");
            total = count.asInt();
            var rows = total==0 && root.path(itemsField).isNull()?List.<JsonNode>of():array(root, itemsField);
            if (rows.size()>PAGE_SIZE || offset+rows.size()>total)
                throw new DnsTransport.Failure(502);
            for (var row:rows) {
                if (!seen.add(responseId(row,idField))) throw new DnsConflict("DNSPod 列表已变化，请刷新后重试");
                result.add(row);
            }
            offset += rows.size();
            if (offset==total) return result;
            if (rows.isEmpty()) throw new DnsTransport.Failure(502);
        }
        throw new DnsTransport.Failure(502);
    }

    public List<Zone> zones(Account a) {
        return pages(a,"DescribeDomainList",Map.of("Type","ALL"),"DomainList","DomainCountInfo","DomainTotal","DomainId")
            .stream().map(n->new Zone(responseId(n,"DomainId"),
                ascii(n.path("Punycode").asText("").isBlank()?n.path("Name").asText():n.path("Punycode").asText(),false),
                n.path("Status").asText(""))).toList();
    }

    private static Map<String,Object> domain(Zone z) {
        return Map.of("Domain", z.name(), "DomainId", numberId(z.id()));
    }
    private static Map<String,Object> recordParams(Zone z,String id) {
        var params = new LinkedHashMap<>(domain(z));
        params.put("RecordId",numberId(id));
        return params;
    }

    public List<DnsRecord> records(Account a, String zoneId) {
        numberId(zoneId);
        var z = findZone(a,zoneId);
        var params = new LinkedHashMap<>(domain(z));
        params.put("ErrorOnEmpty","no");
        return pages(a,"DescribeRecordList",params,"RecordList","RecordCountInfo","TotalCount","RecordId")
            .stream().map(n->record(n,z,false)).toList();
    }

    // List and detail endpoints use different field names; normalize the revision to the same schema.
    private DnsRecord record(JsonNode n, Zone z, boolean detail) {
        String id=responseId(n, detail?"Id":"RecordId");
        String relative=n.path(detail?"SubDomain":"Name").asText("");
        String type=n.path(detail?"RecordType":"Type").asText("");
        String status=detail?switch(n.path("Enabled").asInt(-1)) {
            case 1 -> "ENABLE"; case 0 -> "DISABLE"; default -> "";
        }:n.path("Status").asText("");
        String line=n.path(detail?"RecordLine":"Line").asText("");
        String lineId=n.path(detail?"RecordLineId":"LineId").asText("");
        String monitor=n.path("MonitorStatus").asText("");
        String comment=n.path("Remark").asText("");
        String raw=n.path("Value").asText("");
        int mx=n.path("MX").asInt(-1);
        int ttl=n.path("TTL").asInt(0);
        String updated=n.path("UpdatedOn").asText("");
        var weight=n.path("Weight");
        boolean normalWeight=weight.isNull() || (weight.isIntegralNumber() && weight.canConvertToInt() && weight.asInt(-1)==0);
        boolean defaultNs=n.path("DefaultNS").asBoolean(false);
        boolean editable=zoneEnabled(z) && TYPES.contains(type) && "ENABLE".equals(status)
            && "0".equals(lineId) && ("默认".equals(line) || "default".equalsIgnoreCase(line))
            && n.path("MonitorStatus").isTextual() && monitor.isBlank()
            && normalWeight && !defaultNs && n.path("TTL").isIntegralNumber() && n.path("TTL").canConvertToInt() && ttl>0 && ttl<=86400
            && (!detail || n.path("Enabled").isIntegralNumber())
            && !updated.isBlank() && n.path("Value").isTextual() && !raw.isBlank()
            && (type.equals("MX")?n.path("MX").isIntegralNumber()&&mx>=0&&mx<=65535:mx==0);
        String name=relative.equals("@")?z.name():stripDot(relative)+"."+z.name();
        String value=type.equals("MX")?mx+" "+stripDot(raw):raw;
        if (type.equals("CNAME") || type.equals("NS")) value=stripDot(raw);
        try {
            name=relative.equals("@")?ascii(z.name(),false):ascii(relative+"."+z.name(),true);
            if (type.equals("NS") && name.equalsIgnoreCase(z.name())) editable=false;
            if (type.equals("CNAME") && name.equalsIgnoreCase(z.name())) editable=false;
            if (TYPES.contains(type)) {
                String normalized=validateValue(type,value);
                if (type.equals("TXT") && !normalized.equals(value)) editable=false;
                else value=normalized;
            }
        } catch (IllegalArgumentException e) { editable=false; }
        if (relative.isBlank()) editable=false;
        String weightRevision=normalWeight?"0":weight.toString();
        String revision=TencentSigner.hash(json(List.of(z.id(),z.name(),id,name,type,ttl,value,line,lineId,status,
            comment,weightRevision,monitor,updated,mx,editable)));
        return new DnsRecord(id,name,type,ttl,List.of(value),null,status,comment,line,editable,revision);
    }

    private static boolean zoneEnabled(Zone z) { return "ENABLE".equalsIgnoreCase(z.status()); }
    private static void requireWritable(Zone z) {
        if (!zoneEnabled(z)) throw new IllegalArgumentException("此 DNSPod 域名当前不可修改");
    }

    private DnsRecord describe(Account a, Zone z, String rid) {
        var n=api(a,"DescribeRecord",recordParams(z,rid)).path("RecordInfo");
        if (!n.isObject() || !responseId(n,"DomainId").equals(z.id()) || !responseId(n,"Id").equals(rid))
            throw new DnsTransport.Failure(502);
        return record(n,z,true);
    }
    private Map<String,Object> payload(Zone z, RecordInput input) {
        if (input==null || input.values()==null || input.values().size()!=1)
            throw new IllegalArgumentException("DNSPod 每条记录仅支持一个值");
        var in=DnsValidation.validate(input,z.name(),false,false);
        var body=new LinkedHashMap<>(domain(z));
        body.put("SubDomain",in.name().equals(z.name())?"@":in.name().substring(0,in.name().length()-z.name().length()-1));
        body.put("RecordType",in.type());
        body.put("RecordLine","默认");
        body.put("RecordLineId","0");
        body.put("TTL",in.ttl());
        String value=in.values().getFirst();
        if (in.type().equals("MX")) {
            var parts=value.split(" ",2);
            body.put("MX",Integer.parseInt(parts[0]));
            value=parts[1];
        }
        body.put("Value",value);
        body.put("Remark",in.comment());
        // Only enabled default-line records can be written; no Weight or DNSSEC force override.
        body.put("Status","ENABLE");
        return body;
    }
    public DnsRecord create(Account a,String zoneId,RecordInput input) {
        numberId(zoneId);
        var z=findZone(a,zoneId); requireWritable(z);
        var body=payload(z,input);
        String rid=responseId(api(a,"CreateRecord",body),"RecordId");
        return describe(a,z,rid);
    }
    public DnsRecord update(Account a,String zoneId,String rid,RecordInput input) {
        numberId(zoneId); numberId(rid);
        var z=findZone(a,zoneId); requireWritable(z);
        var old=describe(a,z,rid);
        if(input==null) throw new IllegalArgumentException("需要记录信息");
        checkRevision(old,input.revision());
        if(!old.type().equals(input.type())) throw new IllegalArgumentException("请新建记录，不支持直接变更记录类型");
        var body=payload(z,input);
        body.put("RecordId",numberId(rid));
        String changed=responseId(api(a,"ModifyRecord",body),"RecordId");
        if (!rid.equals(changed)) throw new DnsTransport.Failure(502);
        return describe(a,z,rid);
    }
    public void delete(Account a,String zoneId,String rid,String revision) {
        numberId(zoneId); numberId(rid);
        var z=findZone(a,zoneId); requireWritable(z);
        checkRevision(describe(a,z,rid),revision);
        api(a,"DeleteRecord",recordParams(z,rid));
    }
}
