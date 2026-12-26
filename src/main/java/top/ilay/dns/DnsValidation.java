package top.ilay.dns;

import java.net.IDN;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.fasterxml.jackson.databind.JsonNode;
import static top.ilay.dns.Models.*;

final class DnsValidation {
    static final List<String> TYPES = List.of("A", "AAAA", "CNAME", "TXT", "MX", "NS");
    static final Set<String> PROXY_TYPES = Set.of("A", "AAAA", "CNAME");
    private DnsValidation() {}
    static String required(String text, int max, String label) {
        if (text == null || text.isBlank() || text.length() > max || text.chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException(label + "无效");
        return text.strip();
    }
    static String credential(String text, String label) {
        String s = required(text, 512, label);
        if (!s.matches("[A-Za-z0-9_+/=\\-]+")) throw new IllegalArgumentException(label + "格式无效");
        return s;
    }
    static String id(String s) {
        if (s == null || !s.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("无效 ID");
        return s;
    }
    static String region(String s) {
        if (s == null || !s.matches("[a-z]{2}(-[a-z0-9]{1,24}){1,3}-[0-9]{1,3}"))
            throw new IllegalArgumentException("区域 ID 无效，例如 cn-north-4");
        return s;
    }
    static String stripDot(String s) { return s.endsWith(".") ? s.substring(0,s.length()-1) : s; }
    static String ascii(String value, boolean owner) {
        String raw = stripDot(required(value, 253, "域名"));
        var parts = raw.split("\\.", -1);
        var out = new java.util.ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String label = parts[i];
            if (owner && i == 0 && label.equals("*")) { out.add(label); continue; }
            String converted;
            try { converted = IDN.toASCII(label, owner ? 0 : IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT); }
            catch (Exception e) { throw new IllegalArgumentException("域名格式错误"); }
            if (!converted.matches(owner ? "[a-z0-9_](?:[a-z0-9_-]{0,61}[a-z0-9_])?" : "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))
                throw new IllegalArgumentException("域名格式错误");
            out.add(converted);
        }
        String result = String.join(".", out);
        if (result.length() > 253) throw new IllegalArgumentException("域名过长");
        return result;
    }
    static String owner(String name, String zone) {
        String z = ascii(zone, false);
        if ("@".equals(name)) return z;
        String n = ascii(name, true);
        if (n.equals(z) || n.endsWith("." + z)) return n;
        if (name.endsWith(".")) throw new IllegalArgumentException("完整主机名必须属于当前域名");
        return ascii(n + "." + z, true);
    }
    static RecordInput validate(RecordInput input, String zone, boolean many, boolean proxy) {
        if (input == null || !TYPES.contains(input.type())) throw new IllegalArgumentException("暂不支持编辑此记录类型");
        String name = owner(input.name(), zone);
        if (input.type().equals("NS") && name.equals(ascii(zone,false))) throw new IllegalArgumentException("根域名 NS 记录禁止修改");
        if (input.type().equals("CNAME") && name.equals(ascii(zone,false)) && !proxy)
            throw new IllegalArgumentException("华为云根域名不支持普通 CNAME");
        int ttl = input.ttl() == null ? 300 : input.ttl();
        if (ttl < (proxy ? 60 : 1) || ttl > 86400) {
            if (!(proxy && ttl == 1)) throw new IllegalArgumentException("TTL 超出支持范围");
        }
        boolean proxied = Boolean.TRUE.equals(input.proxied());
        if (proxied && (!proxy || !PROXY_TYPES.contains(input.type()))) throw new IllegalArgumentException("此记录不支持代理");
        if (proxied) ttl = 1;
        if (input.values() == null || input.values().isEmpty() || input.values().size() > (many ? 100 : 1))
            throw new IllegalArgumentException(many ? "请输入 1–100 个记录值" : "Cloudflare 每条记录仅支持一个值");
        List<String> values = input.values().stream().map(v -> validateValue(input.type(),v)).distinct().toList();
        if (input.type().equals("CNAME") && values.size() != 1) throw new IllegalArgumentException("CNAME 只允许一个目标");
        String comment = input.comment() == null ? "" : input.comment().strip();
        if (comment.length() > 100 || comment.chars().anyMatch(c -> c < 32 || c == 127)) throw new IllegalArgumentException("备注须不超过 100 字且无换行");
        return new RecordInput(name, input.type(),ttl,values,proxied,comment,input.revision());
    }
    static String validateValue(String type, String value) {
        String v = required(value, 4096, "记录值");
        switch(type) {
            case "A" -> {
                String[] p = v.split("\\.", -1);
                if (p.length != 4) throw new IllegalArgumentException("A 记录必须是 IPv4 地址");
                for(String x:p) if(!x.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(x)>255) throw new IllegalArgumentException("IPv4 地址无效");
            }
            case "AAAA" -> {
                if (!v.contains(":") || !v.matches("[0-9a-fA-F:.]+")) throw new IllegalArgumentException("AAAA 记录必须是 IPv6 地址");
                try { InetAddress.getByName(v); } catch(Exception e) { throw new IllegalArgumentException("IPv6 地址无效"); }
            }
            case "CNAME", "NS" -> v = ascii(v,false);
            case "MX" -> {
                var parts = v.split("\\s+",2);
                if (parts.length != 2 || !parts[0].matches("[0-9]{1,5}") || Integer.parseInt(parts[0]) > 65535)
                    throw new IllegalArgumentException("MX 格式：10 mail.example.com");
                v = Integer.parseInt(parts[0]) + " " + ascii(parts[1],false);
            }
            case "TXT" -> { /* Provider-specific quoting is handled by the adapter. */ }
            default -> throw new IllegalArgumentException("不支持的记录类型");
        }
        return v;
    }
    static String revision(JsonNode node) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(node.toString().getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e) { throw new IllegalStateException("无法生成记录版本"); }
    }
    static void checkRevision(DnsRecord existing, String revision) {
        if (!existing.editable()) throw new IllegalArgumentException("此记录为系统或高级记录，只读");
        if (revision==null || !MessageDigest.isEqual(existing.revision().getBytes(StandardCharsets.UTF_8),revision.getBytes(StandardCharsets.UTF_8)))
            throw new DnsConflict("记录已变化，请刷新后重试");
    }
    static class DnsConflict extends RuntimeException { DnsConflict(String message) { super(message); } }
}
