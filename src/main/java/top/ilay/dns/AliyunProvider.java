package top.ilay.dns;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static top.ilay.dns.Models.*;
import static top.ilay.dns.DnsValidation.*;

/** Public authoritative DNS only; advanced or inactive records are visible but read-only. */
@Component
public class AliyunProvider extends ProviderSupport {
    private static final String ENDPOINT = "https://alidns.aliyuncs.com/";
    private static final String VERSION = "2015-01-09";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 50;

    public AliyunProvider(DnsTransport http) {
        super(http);
    }

    @Override
    public ProviderInfo info() {
        return new ProviderInfo("aliyun", "阿里云 DNS", false, false, TYPES,
            "AccessKey ID", "AccessKey Secret", "", false);
    }

    @Override
    public void validate(Account account) {
        credential(account.accessKey(), "AccessKey ID");
        credential(account.secretKey(), "AccessKey Secret");
    }

    private JsonNode api(Account account, String action, Map<String, String> params) {
        validate(account);
        URI uri = URI.create(ENDPOINT + (params.isEmpty() ? "" : "?" + query(params)));
        var response = http.send("POST", uri, AliyunSigner.sign("POST", uri, action, VERSION,
            account.accessKey(), account.secretKey(), Instant.now(), UUID.randomUUID().toString()), "");
        // Never relay provider messages: they can echo DNS values or credential information.
        if (response == null || !response.isObject() || response.hasNonNull("Code")
            || (response.has("Success") && !response.path("Success").asBoolean())) {
            throw new DnsTransport.Failure(502);
        }
        return response;
    }

    private List<JsonNode> list(Account account, String action, String group, String field,
                                String idField, Map<String, String> extra) {
        var items = new ArrayList<JsonNode>();
        Set<String> seen = new HashSet<>();
        long expectedTotal = -1;
        for (int page = 1; page <= MAX_PAGES; page++) {
            var params = new HashMap<>(extra);
            params.put("PageNumber", Integer.toString(page));
            params.put("PageSize", Integer.toString(PAGE_SIZE));
            JsonNode root = api(account, action, params);
            JsonNode total = root.path("TotalCount");
            if (!total.isIntegralNumber() || total.asLong() < 0) throw new DnsTransport.Failure(502);
            if (total.asLong() > (long) PAGE_SIZE * MAX_PAGES)
                throw new IllegalArgumentException("资源超过 5000 条，请缩小授权范围");
            if (expectedTotal >= 0 && expectedTotal != total.asLong())
                throw new DnsConflict("阿里云列表已变化，请刷新后重试");
            expectedTotal = total.asLong();
            JsonNode values = root.path(group).path(field);
            if (expectedTotal == 0 && (values.isMissingNode() || values.isNull())) return List.of();
            List<JsonNode> rows = array(root.path(group), field);
            if (rows.size() > PAGE_SIZE || items.size() + rows.size() > expectedTotal)
                throw new DnsTransport.Failure(502);
            for (var row : rows) {
                if (!seen.add(DnsValidation.id(row.path(idField).asText()))) {
                    throw new DnsTransport.Failure(502);
                }
                items.add(row);
            }
            if (items.size() == expectedTotal) return items;
            if (rows.isEmpty()) throw new DnsTransport.Failure(502);
        }
        throw new IllegalArgumentException("资源超过 5000 条，请缩小授权范围");
    }

    @Override
    public List<Zone> zones(Account account) {
        return list(account, "DescribeDomains", "Domains", "Domain", "DomainId", Map.of())
            .stream().map(row -> new Zone(DnsValidation.id(row.path("DomainId").asText()),
                ascii(row.path("DomainName").asText(), false),
                row.path("InstanceExpired").asBoolean(false) ? "EXPIRED" : "ACTIVE")).toList();
    }

    private List<DnsRecord> records(Account account, Zone zone) {
        return list(account, "DescribeDomainRecords", "DomainRecords", "Record", "RecordId",
            Map.of("DomainName", zone.name())).stream().map(row -> record(row, zone)).toList();
    }

    @Override
    public List<DnsRecord> records(Account account, String zoneId) {
        return records(account, findZone(account, zoneId));
    }

    private DnsRecord record(JsonNode row, Zone zone) {
        String id = DnsValidation.id(row.path("RecordId").asText());
        String rr = row.path("RR").asText("");
        String domain = ascii(row.path("DomainName").asText(), false);
        if (!domain.equals(zone.name())) throw new DnsTransport.Failure(502);
        // API returns a relative RR; treating an FQDN as a relative RR would map incorrectly.
        String name = "@".equals(rr) ? domain : rr + "." + domain;
        String type = row.path("Type").asText("");
        int ttl = row.path("TTL").asInt(0);
        String status = row.path("Status").asText("");
        String line = row.path("Line").asText("");
        String remark = row.path("Remark").asText("");
        String value = row.path("Value").asText("");
        int priority = row.path("Priority").asInt(0);
        int weight = row.path("Weight").asInt(1);
        boolean locked = row.path("Locked").asBoolean(false);
        boolean loadBalanced = row.path("LbaStatus").asBoolean(false);
        if ("MX".equals(type)) value = priority + " " + value;
        List<String> values = List.of(value);
        boolean editable = TYPES.contains(type) && "ACTIVE".equals(zone.status())
            && "Enable".equals(status) && "default".equals(line)
            && row.path("Locked").isBoolean() && !locked && !loadBalanced && weight == 1
            && ttl >= 1 && ttl <= 86400 && !value.isBlank()
            && !("@".equals(rr) && ("NS".equals(type) || "CNAME".equals(type)));
        if (editable) {
            try {
                name = ascii(name, true);
                validateValue(type, value);
                if ("MX".equals(type) && (priority < 1 || priority > 50)) editable = false;
            } catch (IllegalArgumentException e) {
                editable = false;
            }
        }
        String revision = AliyunSigner.hash(json(List.of(id, domain, rr, type, ttl, values, status,
            remark, line, priority, weight, locked, loadBalanced,
            row.path("UpdateTimestamp").asText(""), editable)));
        return new DnsRecord(id, name, type, ttl, values, null, status, remark, line, editable, revision);
    }

    private DnsRecord existing(Account account, Zone zone, String recordId) {
        DnsValidation.id(recordId);
        // List within the selected zone rather than trusting a global RecordId.
        return records(account, zone).stream().filter(r -> r.id().equals(recordId)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("未找到此域名下的记录，请刷新后重试"));
    }

    private static Map<String, String> params(RecordInput input, Zone zone) {
        if (!"ACTIVE".equals(zone.status())) throw new IllegalArgumentException("此域名已过期，只读");
        var in = DnsValidation.validate(new RecordInput(input.name(), input.type(), input.ttl(),
            input.values(), input.proxied(), "", input.revision()), zone.name(), false, false);
        String rr = in.name().equals(zone.name()) ? "@"
            : in.name().substring(0, in.name().length() - zone.name().length() - 1);
        String value = in.values().getFirst();
        Map<String, String> params = new HashMap<>();
        params.put("RR", rr);
        params.put("Type", in.type());
        params.put("TTL", String.valueOf(in.ttl()));
        params.put("Line", "default");
        if ("MX".equals(in.type())) {
            String[] parts = value.split(" ", 2);
            int priority = Integer.parseInt(parts[0]);
            if (priority < 1 || priority > 50) throw new IllegalArgumentException("阿里云 MX 优先级须为 1–50");
            params.put("Priority", parts[0]);
            value = parts[1];
        }
        params.put("Value", value);
        return params;
    }

    private static void unchangedComment(RecordInput input, String previous) {
        if (input == null) throw new IllegalArgumentException("缺少记录信息");
        String comment = input.comment() == null ? "" : input.comment();
        if (!previous.equals(comment))
            throw new IllegalArgumentException("阿里云备注暂仅供查看，请在阿里云控制台修改");
    }

    @Override
    public DnsRecord create(Account account, String zoneId, RecordInput input) {
        Zone zone = findZone(account, zoneId);
        unchangedComment(input, "");
        var params = params(input, zone);
        params.put("DomainName", zone.name());
        JsonNode added = api(account, "AddDomainRecord", params);
        return existing(account, zone, added.path("RecordId").asText());
    }

    @Override
    public DnsRecord update(Account account, String zoneId, String recordId, RecordInput input) {
        Zone zone = findZone(account, zoneId);
        DnsRecord old = existing(account, zone, recordId);
        if (input == null) throw new IllegalArgumentException("缺少记录信息");
        checkRevision(old, input.revision());
        unchangedComment(input, old.comment());
        var params = params(input, zone);
        if (!old.type().equals(input.type())) throw new IllegalArgumentException("请新建记录，不支持直接变更记录类型");
        params.put("RecordId", recordId);
        api(account, "UpdateDomainRecord", params);
        return existing(account, zone, recordId);
    }

    @Override
    public void delete(Account account, String zoneId, String recordId, String revision) {
        Zone zone = findZone(account, zoneId);
        checkRevision(existing(account, zone, recordId), revision);
        api(account, "DeleteDomainRecord", Map.of("RecordId", recordId));
    }
}
