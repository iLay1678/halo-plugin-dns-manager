package top.ilay.dns;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static top.ilay.dns.Models.*;

class ProviderTest {
    static final Account CF=new Account("a","CF","cloudflare","","","dummy-token");
    static final Account HW=new Account("b","HW","huaweicloud","cn-north-4","DUMMYAK","DUMMYSK");
    static final String CF_ZONE="{\"success\":true,\"result\":[{\"id\":\"z1\",\"name\":\"example.com\",\"status\":\"active\"}],\"result_info\":{\"total_pages\":1}}";
    static final String HW_ZONE="{\"zones\":[{\"id\":\"z1\",\"name\":\"example.com.\",\"status\":\"ACTIVE\"}],\"metadata\":{\"total_count\":1}}";
    static final String CF_RECORD="{\"id\":\"r1\",\"name\":\"www.example.com\",\"type\":\"A\",\"content\":\"192.0.2.1\",\"ttl\":300,\"proxied\":false,\"comment\":\"old\",\"modified_on\":\"2026-01-01\"}";
    static final String HW_RECORD="{\"id\":\"r1\",\"name\":\"www.example.com.\",\"type\":\"A\",\"records\":[\"192.0.2.1\",\"192.0.2.2\"],\"ttl\":300,\"status\":\"ACTIVE\",\"default\":false,\"line\":\"default_view\",\"description\":\"old\",\"weight\":1,\"updated_at\":\"2026-01-01\"}";
    static JsonNode j(String s) { try{return ProviderSupport.JSON.readTree(s);}catch(Exception e){throw new AssertionError(e);} }
    static String cfOne(String s){return "{\"success\":true,\"result\":"+s+"}";}
    static String cfList(String s){return "{\"success\":true,\"result\":["+s+"],\"result_info\":{\"total_pages\":1}}";}
    static String hwList(String s){return "{\"recordsets\":["+s+"],\"metadata\":{\"total_count\":1}}";}
    static RecordInput in(String rev){return new RecordInput("www","A",300,List.of("192.0.2.9"),true,"new",rev);}
    static class Fake implements DnsTransport {
        record Call(String method,URI uri,Map<String,String> headers,JsonNode body){}
        final Queue<String> replies=new ArrayDeque<>();
        final List<Call> calls=new ArrayList<>();
        Fake(String... responses){replies.addAll(List.of(responses));}
        public JsonNode send(String method,URI uri,Map<String,String> headers,String body){
            calls.add(new Call(method,uri,headers,body.isEmpty()?j("{}"):j(body)));
            assertFalse(replies.isEmpty(),"unexpected provider request");return j(replies.remove());
        }
    }
    @Test void cloudflareListCreateUpdateDelete() {
        Fake f=new Fake(CF_ZONE,cfList(CF_RECORD),CF_ZONE,cfOne(CF_RECORD),CF_ZONE,cfOne(CF_RECORD),cfOne(CF_RECORD),CF_ZONE,cfOne(CF_RECORD),cfOne("{\"id\":\"r1\"}"));
        var p=new CloudflareProvider(f);
        var record=p.records(CF,"z1").getFirst();
        assertEquals("www.example.com",record.name());assertTrue(record.editable());
        p.create(CF,"z1",in(null));
        var create=f.calls.get(3);assertEquals("POST",create.method());assertTrue(create.body().path("proxied").asBoolean());assertEquals(1,create.body().path("ttl").asInt());assertEquals("www.example.com",create.body().path("name").asText());
        p.update(CF,"z1","r1",in(record.revision()));
        assertEquals("PATCH",f.calls.get(6).method());assertEquals("Bearer dummy-token",f.calls.get(6).headers().get("Authorization"));
        p.delete(CF,"z1","r1",record.revision());
        assertEquals("DELETE",f.calls.get(9).method());assertTrue(f.replies.isEmpty());
    }
    @Test void huaweiRecordsetsListCreateUpdateDelete() {
        var f=new Fake(HW_ZONE,hwList(HW_RECORD),HW_ZONE,HW_RECORD,HW_ZONE,HW_RECORD,HW_RECORD,HW_ZONE,HW_RECORD,HW_RECORD);
        var p=new HuaweiProvider(f);p.validate(HW);
        var rec=p.records(HW,"z1").getFirst();assertEquals(List.of("192.0.2.1","192.0.2.2"),rec.values());assertTrue(rec.editable());
        var input=new RecordInput("@","MX",3600,List.of("10 mail1.example.net","20 mail2.example.net"),false,"",null);
        p.create(HW,"z1",input);
        var c=f.calls.get(3);assertEquals("POST",c.method());assertEquals("/v2.1/zones/z1/recordsets",c.uri().getPath());
        assertEquals("example.com.",c.body().path("name").asText());assertEquals("10 mail1.example.net.",c.body().path("records").get(0).asText());assertEquals(2,c.body().path("records").size());assertEquals("default_view",c.body().path("line").asText());
        assertTrue(c.headers().get("Authorization").startsWith("SDK-HMAC-SHA256 Access=DUMMYAK, SignedHeaders=content-type;host;x-sdk-date, Signature="));
        assertEquals("dns.cn-north-4.myhuaweicloud.com",c.uri().getHost());
        p.update(HW,"z1","r1",new RecordInput("www","A",600,List.of("192.0.2.9"),false,"",rec.revision()));
        var u=f.calls.get(6);assertEquals("PUT",u.method());assertFalse(u.body().has("weight"));assertFalse(u.body().has("line"));
        p.delete(HW,"z1","r1",rec.revision());assertEquals("DELETE",f.calls.get(9).method());assertTrue(f.replies.isEmpty());
    }
    @Test void staleRevisionAndForeignZoneAreRejectedBeforeMutation() {
        var f=new Fake(CF_ZONE,cfOne(CF_RECORD));
        var p=new CloudflareProvider(f);
        assertThrows(DnsValidation.DnsConflict.class,()->p.update(CF,"z1","r1",in("wrong")));
        assertEquals(2,f.calls.size());assertTrue(f.calls.stream().allMatch(c->c.method().equals("GET")));
        var foreign=new Fake(CF_ZONE);assertThrows(IllegalArgumentException.class,()->new CloudflareProvider(foreign).create(CF,"another",in(null)));assertEquals(1,foreign.calls.size());
    }
    @Test void huaweiProtectedDefaultAndAdvancedRecordsCannotBeDeleted() {
        var system=HW_RECORD.replace("\"default\":false","\"default\":true");
        var f=new Fake(HW_ZONE,hwList(system),HW_ZONE,system);
        var p=new HuaweiProvider(f);var result=p.records(HW,"z1").getFirst();
        assertFalse(result.editable());assertThrows(IllegalArgumentException.class,()->p.delete(HW,"z1","r1",result.revision()));
        assertTrue(f.calls.stream().allMatch(c->c.method().equals("GET")));
    }
    @Test void providerPaginationAndDuplicateSafety() {
        String first=CF_ZONE.replace("\"total_pages\":1","\"total_pages\":2");
        String second=CF_ZONE.replace("z1","z2").replace("example.com","other.net").replace("\"total_pages\":1","\"total_pages\":2");
        var cf=new Fake(first,second);assertEquals(2,new CloudflareProvider(cf).zones(CF).size());assertTrue(cf.calls.get(1).uri().getQuery().contains("page=2"));
        String h1=HW_ZONE.replace("\"total_count\":1","\"total_count\":2");
        String h2=h1.replace("z1","z2").replace("example.com","other.net");
        var hw=new Fake(h1,h2);assertEquals(2,new HuaweiProvider(hw).zones(HW).size());assertTrue(hw.calls.get(1).uri().getQuery().contains("offset=1"));
    }
    @Test void validationSupportsIdnAndAllCommonTypes() {
        assertEquals("www.example.com",DnsValidation.owner("www","example.com"));
        assertEquals("example.com",DnsValidation.owner("@","example.com"));
        assertEquals("*.example.com",DnsValidation.owner("*","example.com"));
        assertEquals("xn--bcher-kva.example.com",DnsValidation.owner("bücher","example.com"));
        assertThrows(IllegalArgumentException.class,()->DnsValidation.owner("evil.com.","example.com"));
        assertThrows(IllegalArgumentException.class,()->DnsValidation.validateValue("A","1.2.3.256"));
        assertThrows(IllegalArgumentException.class,()->DnsValidation.validateValue("AAAA","example.com"));
        assertEquals("2001:db8::1",DnsValidation.validateValue("AAAA","2001:db8::1"));
        assertEquals("10 mail.example.com",DnsValidation.validateValue("MX","10 mail.example.com."));
        assertEquals("\"v=spf1 -all\"",HuaweiProvider.formatValue("TXT","v=spf1 -all"));
        assertThrows(IllegalArgumentException.class,()->DnsValidation.region("evil.com/path"));
        assertThrows(IllegalArgumentException.class,()->DnsValidation.id("../other"));
    }
    @Test void officialCanonicalRequestHashAndSyntheticSignature() {
        URI uri=URI.create("https://service.region.example.com/v1/77b6a44cba5143ab91d13ab9a8ff44fd/vpcs?limit=2&marker=13551d6b-755d-4757-b956-536f674975c0");
        String canonical=HuaweiSigner.canonical("GET",uri,"20191115T033655Z","");
        assertEquals("b25362e603ee30f4f25e7858e8a7160fd36e803bb2dfe206278659d71a9bcd7a",HuaweiSigner.hash(canonical));
        var headers=HuaweiSigner.sign("GET",uri,"DUMMYAK","DUMMYSK","",Instant.parse("2019-11-15T03:36:55Z"));
        assertEquals("20191115T033655Z",headers.get("X-Sdk-Date"));
        assertTrue(headers.get("Authorization").matches("SDK-HMAC-SHA256 Access=DUMMYAK, SignedHeaders=content-type;host;x-sdk-date, Signature=[a-f0-9]{64}"));
    }
    @Test void accountRegistryDoesNotExposeCredentialsAndRejectsInvalidRegion() throws Exception {
        var registry=new ProviderRegistry(List.of(new CloudflareProvider(new Fake()),new HuaweiProvider(new Fake())));
        assertEquals(2,registry.list().size());
        var store=new AccountStore(null,registry);
        var account=store.build("test",new AccountInput("my dns","cloudflare","","","dummy-token"),null);
        String response=ProviderSupport.JSON.writeValueAsString(account.view());
        assertFalse(response.contains("dummy-token"));assertFalse(response.contains("secretKey"));
        var rotated=store.build("test",new AccountInput("renamed","cloudflare","","",""),account);
        assertEquals(account.secretKey(),rotated.secretKey());
        assertThrows(IllegalArgumentException.class,()->store.build("test",new AccountInput("test","huaweicloud","evil.com","DUMMYAK","DUMMYSK"),null));
    }
    @Test void huaweiPublicDnsSelectsExactlyOneOfficialSite() {
        var f=new Fake(HW_ZONE,HW_ZONE,HW_ZONE);
        var p=new HuaweiProvider(f);
        var intl=new Account("c","international","huaweicloud","ap-southeast-3","DUMMYAK","DUMMYSK");
        var defaultSite=new Account("d","default","huaweicloud","","DUMMYAK","DUMMYSK");
        p.zones(HW); p.zones(intl); p.zones(defaultSite);
        assertEquals("dns.cn-north-4.myhuaweicloud.com",f.calls.get(0).uri().getHost());
        assertEquals("dns.ap-southeast-3.myhuaweicloud.com",f.calls.get(1).uri().getHost());
        assertEquals("dns.cn-north-4.myhuaweicloud.com",f.calls.get(2).uri().getHost());
        assertThrows(IllegalArgumentException.class,()->p.zones(new Account("x","legacy","huaweicloud",
            "cn-east-3","DUMMYAK","DUMMYSK")));
        assertEquals(3,f.calls.size());
        var store=new AccountStore(null,new ProviderRegistry(List.of(p)));
        var account=store.build("test",new AccountInput("my dns","huaweicloud","","DUMMYAK","DUMMYSK"),null);
        assertEquals("cn-north-4",account.region());
        assertEquals("ap-southeast-3",store.build("test",
            new AccountInput("intl","huaweicloud","ap-southeast-3","",""),account).region());
        assertThrows(IllegalArgumentException.class,()->store.build("test",
            new AccountInput("test","huaweicloud","cn-east-3","DUMMYAK","DUMMYSK"),null));
    }
    @Test void transportAcceptsOnlyFixedHttpsHosts() {
        var allowed=List.of("api.cloudflare.com","dns.cn-north-4.myhuaweicloud.com",
            "dns.ap-southeast-3.myhuaweicloud.com","alidns.aliyuncs.com","dnspod.tencentcloudapi.com");
        for(String host:allowed) assertTrue(DnsTransport.Http.allowedEndpoint(URI.create("https://"+host+"/")));
        for(String url:List.of("http://api.cloudflare.com/","https://api.cloudflare.com.evil.test/",
            "https://user@api.cloudflare.com/","https://api.cloudflare.com:443/",
            "https://dns.cn-east-3.myhuaweicloud.com/","https://evil.test/","https:///missing"))
            assertFalse(DnsTransport.Http.allowedEndpoint(URI.create(url)));
    }
}
