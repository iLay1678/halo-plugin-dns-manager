package top.ilay.dns;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static top.ilay.dns.Models.*;

class TencentProviderTest {
    private static final Account ACCOUNT=new Account("t","Tencent","tencentcloud","","DUMMYID","DUMMYKEY");
    private static final String ZONE="{\"DomainId\":123,\"Name\":\"example.com\",\"Punycode\":\"example.com\",\"Status\":\"ENABLE\"}";
    private static final String DOMAIN=zones(1,ZONE);
    private static final String ROW="""
        {"RecordId":162,"Name":"www","Type":"A","Value":"192.0.2.1","Status":"ENABLE",
        "Line":"默认","LineId":"0","Weight":null,"MonitorStatus":"","Remark":"old","TTL":300,
        "MX":0,"DefaultNS":false,"UpdatedOn":"2026-01-01 00:00:00"}
        """;
    private static final String DETAIL="""
        {"Id":162,"SubDomain":"www","RecordType":"A","Value":"192.0.2.1","Enabled":1,
        "RecordLine":"默认","RecordLineId":"0","Weight":null,"MonitorStatus":"","Remark":"old","TTL":300,
        "MX":0,"UpdatedOn":"2026-01-01 00:00:00","DomainId":123}
        """;
    private static String wrap(String fields){return "{\"Response\":{\"RequestId\":\"test-request\","+fields+"}}";}
    private static String zones(int total,String rows){return wrap("\"DomainCountInfo\":{\"DomainTotal\":"+total+"},\"DomainList\":["+rows+"]");}
    private static String records(int total,String rows){return wrap("\"RecordCountInfo\":{\"TotalCount\":"+total+"},\"RecordList\":["+rows+"]");}
    private static String detail(String record){return wrap("\"RecordInfo\":"+record);}
    private static final String MUTATED=wrap("\"RecordId\":162");
    private static final String DELETED="{\"Response\":{\"RequestId\":\"delete-test\"}}";
    private static class Fake implements DnsTransport {
        record Call(String action, URI uri, Map<String,String> headers, JsonNode body) {}
        final Queue<String> replies=new ArrayDeque<>();
        final List<Call> calls=new ArrayList<>();
        Fake(String... responses){replies.addAll(List.of(responses));}
        public JsonNode send(String method,URI uri,Map<String,String> headers,String body){
            assertEquals("POST",method); assertEquals("https://dnspod.tencentcloudapi.com/",uri.toString());
            assertFalse(headers.containsKey("Host"), "HttpClient supplies Host");
            assertFalse(headers.containsKey("X-TC-Region"));
            assertEquals("2021-03-23",headers.get("X-TC-Version"));
            assertEquals("application/json; charset=utf-8",headers.get("Content-Type"));
            assertTrue(headers.get("Authorization").matches("TC3-HMAC-SHA256 Credential=DUMMYID/[0-9-]+/dnspod/tc3_request, SignedHeaders=content-type;host;x-tc-action, Signature=[a-f0-9]{64}"));
            assertNotNull(headers.get("X-TC-Timestamp"));
            try{
                calls.add(new Call(headers.get("X-TC-Action"),uri,headers,ProviderSupport.JSON.readTree(body)));
                assertFalse(replies.isEmpty(),"unexpected request");
                return ProviderSupport.JSON.readTree(replies.remove());
            }catch(java.io.IOException e){throw new AssertionError(e);}
        }
        void noMutation(){assertTrue(calls.stream().allMatch(c->c.action().startsWith("Describe")));}
    }
    @Test void officialCanonicalHashAndIndependentDummySignature() {
        // Public TC3 documentation example (https://cloud.tencent.com/document/product/214/30671).
        String payload="{\"Limit\": 1, \"Filters\": [{\"Values\": [\"\\u672a\\u547d\\u540d\"], \"Name\": \"instance-name\"}]}";
        assertEquals("35e9c5b0e3ae67532d3c9f17ead6c90222632e5b1ff7f6e89887f1398934f064",TencentSigner.hash(payload));
        assertEquals("7019a55be8395899b900fb5564e4200d984910f34794a27cb3fb7d10ff6a1e84",
            TencentSigner.hash(TencentSigner.canonical("cvm.tencentcloudapi.com","DescribeInstances",payload)));
        var headers=TencentSigner.sign("DescribeDomainList","DUMMYID","DUMMYKEY","{\"Limit\":100,\"Offset\":0,\"Type\":\"ALL\"}",Instant.ofEpochSecond(1551113065));
        assertEquals("1551113065",headers.get("X-TC-Timestamp"));
        assertEquals("TC3-HMAC-SHA256 Credential=DUMMYID/2019-02-25/dnspod/tc3_request, SignedHeaders=content-type;host;x-tc-action, Signature=4488f21f875ab898e810419d6e24d4b46263076086e4b739f0a8ef7ccdb293e8",headers.get("Authorization"));
    }
    @Test void listsZonesAndRecordsPagesWithDistinctIds() {
        var f=new Fake(zones(2,ZONE),zones(2,ZONE.replace("123","456").replace("example.com","other.net")),
            DOMAIN,records(2,ROW),records(2,ROW.replace("162","163")));
        var p=new TencentProvider(f);
        p.validate(ACCOUNT);assertFalse(p.info().multipleValues());assertFalse(p.info().proxy());
        assertEquals(List.of("123","456"),p.zones(ACCOUNT).stream().map(Zone::id).toList());
        assertEquals("ALL",f.calls.getFirst().body().path("Type").asText());
        assertEquals(1,f.calls.get(1).body().path("Offset").asInt());
        var list=p.records(ACCOUNT,"123");assertEquals(2,list.size());
        assertEquals("www.example.com",list.getFirst().name());assertTrue(list.getFirst().editable());
        assertEquals(1,f.calls.get(4).body().path("Offset").asInt());
        assertEquals("no",f.calls.get(3).body().path("ErrorOnEmpty").asText());
        assertEquals(123,f.calls.get(3).body().path("DomainId").asLong());
    }
    @Test void createUpdateDeleteUseOfficialFieldsAndFreshRevision() {
        String changed=DETAIL.replace("192.0.2.1","192.0.2.9").replace("old","new").replace("300","600").replace("00:00:00","00:01:00");
        var f=new Fake(DOMAIN,records(1,ROW),DOMAIN,MUTATED,detail(DETAIL),
            DOMAIN,detail(DETAIL),MUTATED,detail(changed),DOMAIN,detail(changed),DELETED);
        var p=new TencentProvider(f);var old=p.records(ACCOUNT,"123").getFirst();
        var created=p.create(ACCOUNT,"123",new RecordInput("www","A",300,List.of("192.0.2.1"),false,"old",null));
        assertEquals(old.revision(),created.revision(),"list and detail revisions must agree");
        var body=f.calls.get(3).body();
        assertEquals("CreateRecord",f.calls.get(3).action());
        assertEquals("www",body.path("SubDomain").asText());assertEquals("A",body.path("RecordType").asText());
        assertEquals("0",body.path("RecordLineId").asText());assertEquals("默认",body.path("RecordLine").asText());
        assertEquals("ENABLE",body.path("Status").asText());assertFalse(body.has("Weight"));assertFalse(body.has("DnssecConflictMode"));
        assertEquals("old",body.path("Remark").asText());
        var updated=p.update(ACCOUNT,"123","162",new RecordInput("www","A",600,List.of("192.0.2.9"),false,"new",old.revision()));
        var up=f.calls.get(7);assertEquals("ModifyRecord",up.action());assertEquals(162,up.body().path("RecordId").asLong());
        assertEquals("new",up.body().path("Remark").asText());assertNotEquals(old.revision(),updated.revision());
        p.delete(ACCOUNT,"123","162",updated.revision());assertEquals("DeleteRecord",f.calls.get(11).action());
        assertEquals(123,f.calls.get(11).body().path("DomainId").asLong());assertTrue(f.replies.isEmpty());
    }
    @Test void mxUsesSeparatePriorityAndSubdomainAtApex() {
        var mx=DETAIL.replace("\"www\"","\"@\"").replace("\"A\"","\"MX\"").replace("192.0.2.1","mail.example.net.").replace("\"MX\":0","\"MX\":10");
        var f=new Fake(DOMAIN,MUTATED,detail(mx));var p=new TencentProvider(f);
        var result=p.create(ACCOUNT,"123",new RecordInput("@","MX",300,List.of("10 mail.example.net."),false,"",null));
        assertEquals("example.com",result.name());assertEquals(List.of("10 mail.example.net"),result.values());
        var body=f.calls.get(1).body();assertEquals("@",body.path("SubDomain").asText());
        assertEquals(10,body.path("MX").asInt());assertEquals("mail.example.net",body.path("Value").asText());
    }
    @Test void protectionRejectsAdvancedPausedSystemAndStaleRecordsBeforeMutation() {
        var advanced=List.of(
            ROW.replace("\"LineId\":\"0\"","\"LineId\":\"10=0\""),
            ROW.replace("\"ENABLE\"","\"DISABLE\""),
            ROW.replace("\"Weight\":null","\"Weight\":10"),
            ROW.replace("\"MonitorStatus\":\"\"","\"MonitorStatus\":\"OK\""),
            ROW.replace("\"DefaultNS\":false","\"DefaultNS\":true"),
            ROW.replace("\"Type\":\"A\"","\"Type\":\"NS\"").replace("\"Name\":\"www\"","\"Name\":\"@\"").replace("192.0.2.1","ns.example.net"),
            ROW.replace("\"Type\":\"A\"","\"Type\":\"CAA\""),
            ROW.replace("\"TTL\":300","\"TTL\":172800"));
        for(var r:advanced){
            var f=new Fake(DOMAIN,records(1,r));
            assertFalse(new TencentProvider(f).records(ACCOUNT,"123").getFirst().editable());
        }
        for(var r:List.of(DETAIL.replace("\"Enabled\":1","\"Enabled\":0"),
                         DETAIL.replace("\"RecordLineId\":\"0\"","\"RecordLineId\":\"10=0\""),
                         DETAIL.replace("\"Weight\":null","\"Weight\":10"),
                         DETAIL.replace("\"MonitorStatus\":\"\"","\"MonitorStatus\":\"OK\""),
                         DETAIL.replace("\"DomainId\":123","\"DomainId\":456"))){
            var f=new Fake(DOMAIN,detail(r));var p=new TencentProvider(f);
            assertThrows(RuntimeException.class,()->p.delete(ACCOUNT,"123","162","stale"));f.noMutation();
        }
        var stale=new Fake(DOMAIN,detail(DETAIL));
        assertThrows(DnsValidation.DnsConflict.class,()->new TencentProvider(stale).delete(ACCOUNT,"123","162","stale"));
        stale.noMutation();
        var foreign=new Fake(DOMAIN);
        assertThrows(IllegalArgumentException.class,()->new TencentProvider(foreign).delete(ACCOUNT,"456","162","stale"));foreign.noMutation();
        var paused=new Fake(DOMAIN.replace("ENABLE","PAUSE"));
        assertThrows(IllegalArgumentException.class,()->new TencentProvider(paused).create(ACCOUNT,"123",new RecordInput("www","A",300,List.of("192.0.2.1"),false,"",null)));paused.noMutation();
    }
    @Test void rejectsDuplicatesTruncationAndInvalidInputs() {
        var duplicate=new Fake(zones(2,ZONE),zones(2,ZONE));
        assertThrows(DnsValidation.DnsConflict.class,()->new TencentProvider(duplicate).zones(ACCOUNT));
        var truncated=new Fake(zones(2,ZONE),zones(2,""));
        assertThrows(DnsTransport.Failure.class,()->new TencentProvider(truncated).zones(ACCOUNT));
        var f=new Fake(DOMAIN);
        assertThrows(IllegalArgumentException.class,()->new TencentProvider(f).create(ACCOUNT,"123",new RecordInput("www","A",300,List.of("192.0.2.1","192.0.2.2"),false,"",null)));f.noMutation();
        assertThrows(IllegalArgumentException.class,()->new TencentProvider(new Fake()).records(ACCOUNT,"../123"));
    }
    @Test void superAdminConsoleEndpointExercisesTencentRecordLifecycle() {
        String changed=DETAIL.replace("192.0.2.1","192.0.2.9").replace("old","new").replace("300","600");
        var fake=new Fake(DOMAIN,records(1,ROW),DOMAIN,MUTATED,detail(DETAIL),
            DOMAIN,detail(DETAIL),MUTATED,detail(changed),DOMAIN,detail(changed),DELETED);
        var registry=new ProviderRegistry(List.of(new TencentProvider(fake)));
        var accounts=new AccountStore(null,registry) {
            @Override public reactor.core.publisher.Mono<Account> get(String id) {
                return id.equals("t")?reactor.core.publisher.Mono.just(ACCOUNT):reactor.core.publisher.Mono.empty();
            }
        };
        var endpoint=new DnsEndpoint(registry,accounts);
        var admin=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("admin","x",
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_super-role")));
        var client=org.springframework.test.web.reactive.server.WebTestClient.bindToRouterFunction(endpoint.endpoint())
            .webFilter((exchange,chain)->chain.filter(exchange).contextWrite(
                org.springframework.security.core.context.ReactiveSecurityContextHolder.withAuthentication(admin))).build();
        String path="/accounts/t/zones/123/records";
        var providers=client.get().uri("/providers").exchange().expectStatus().isOk().expectBodyList(ProviderInfo.class).returnResult().getResponseBody();
        assertNotNull(providers);assertEquals("tencentcloud",providers.getFirst().id());assertFalse(providers.getFirst().multipleValues());
        var listed=client.get().uri(path).exchange().expectStatus().isOk().expectBodyList(DnsRecord.class).returnResult().getResponseBody();
        assertNotNull(listed);var old=listed.getFirst();
        var created=client.post().uri(path).bodyValue(new RecordInput("www","A",300,List.of("192.0.2.1"),false,"old",null))
            .exchange().expectStatus().isOk().expectBody(DnsRecord.class).returnResult().getResponseBody();
        assertNotNull(created);assertEquals("162",created.id());
        var updated=client.put().uri(path+"/162").bodyValue(new RecordInput("www","A",600,List.of("192.0.2.9"),false,"new",old.revision()))
            .exchange().expectStatus().isOk().expectBody(DnsRecord.class).returnResult().getResponseBody();
        assertNotNull(updated);assertEquals("new",updated.comment());
        var deleted=client.post().uri(path+"/162/delete").bodyValue(new DeleteInput(updated.revision())).exchange().expectStatus().isOk()
            .expectBody(Map.class).returnResult().getResponseBody();
        assertNotNull(deleted);assertEquals(true,deleted.get("deleted"));
        assertTrue(fake.replies.isEmpty());
    }
    @Test void explicitEmptyAndProviderErrorNeverExposePayload() {
        var empty=new Fake(wrap("\"Error\":{\"Code\":\"ResourceNotFound.NoDataOfDomain\",\"Message\":\"none\"}"));
        assertTrue(new TencentProvider(empty).zones(ACCOUNT).isEmpty());
        var emptyRecords=new Fake(DOMAIN,records(0,""));
        assertTrue(new TencentProvider(emptyRecords).records(ACCOUNT,"123").isEmpty());
        var unauthorized=new Fake(wrap("\"Error\":{\"Code\":\"AuthFailure.SignatureFailure\",\"Message\":\"DUMMYKEY secret request\"}"));
        var failure=assertThrows(DnsTransport.Failure.class,()->new TencentProvider(unauthorized).zones(ACCOUNT));
        assertEquals(403,failure.status);assertFalse(failure.getMessage().contains("DUMMYKEY"));
        var malformed=new Fake("{\"Response\":{}}");
        assertThrows(DnsTransport.Failure.class,()->new TencentProvider(malformed).zones(ACCOUNT));
    }
}
