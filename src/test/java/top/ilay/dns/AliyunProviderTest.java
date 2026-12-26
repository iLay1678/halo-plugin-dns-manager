package top.ilay.dns;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static top.ilay.dns.Models.*;

class AliyunProviderTest {
    private static final Account ACCOUNT = new Account("a", "Aliyun", "aliyun", "", "TESTAK", "TESTSK");
    private static final String ZONE = """
        {"Domains":{"Domain":[{"DomainId":"z1","DomainName":"example.com","InstanceExpired":false}]},
         "TotalCount":1,"PageNumber":1,"PageSize":100}
        """;
    private static final String RECORD = """
        {"RecordId":"r1","DomainName":"example.com","RR":"www","Type":"A","Value":"192.0.2.1",
         "TTL":600,"Line":"default","Status":"Enable","Locked":false,"Weight":1,"LbaStatus":false,
         "Remark":"old","UpdateTimestamp":123}
        """;
    private static final String CREATED = """
        {"RecordId":"r1","RequestId":"mock"}
        """;

    private static String list(String record) {
        return "{\"DomainRecords\":{\"Record\":[" + record + "]},\"TotalCount\":1}";
    }

    private static RecordInput input(String name, String type, List<String> values, String remark, String revision) {
        return new RecordInput(name, type, 600, values, false, remark, revision);
    }

    private static RecordInput update(String revision) {
        return input("www", "A", List.of("192.0.2.9"), "old", revision);
    }

    @Test
    void officialV3SignatureVector() {
        URI uri = URI.create("https://ecs.cn-shanghai.aliyuncs.com/"
            + "?ImageId=win2019_1809_x64_dtc_zh-cn_40G_alibase_20230811.vhd&RegionId=cn-shanghai");
        var headers = AliyunSigner.sign("POST", uri, "RunInstances", "2014-05-26", "YourAccessKeyId",
            "YourAccessKeySecret", Instant.parse("2023-10-26T10:22:32Z"), "3156853299f313e23d1673dc12e1703d");
        assertEquals("ACS3-HMAC-SHA256 Credential=YourAccessKeyId,"
            + "SignedHeaders=host;x-acs-action;x-acs-content-sha256;x-acs-date;x-acs-signature-nonce;x-acs-version,"
            + "Signature=06563a9e1b43f5dfe96b81484da74bceab24a1d853912eee15083a6f0f3283c0",
            headers.get("Authorization"));
        assertFalse(headers.containsKey("host"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            headers.get("x-acs-content-sha256"));
    }

    @Test
    void zonesAndRecordsPagination() {
        String page1 = ZONE.replace("\"TotalCount\":1", "\"TotalCount\":2");
        String page2 = page1.replace("z1", "z2").replace("example.com", "other.net").replace("\"PageNumber\":1", "\"PageNumber\":2");
        var f = new ProviderTest.Fake(page1, page2);
        var provider = new AliyunProvider(f);
        assertEquals(List.of("example.com", "other.net"), provider.zones(ACCOUNT).stream().map(Zone::name).toList());
        assertTrue(f.calls.get(1).uri().getQuery().contains("PageNumber=2"));
        String rec1 = list(RECORD).replace("\"TotalCount\":1", "\"TotalCount\":2");
        String rec2 = rec1.replace("r1", "r2").replace("www", "api");
        var g = new ProviderTest.Fake(ZONE, rec1, rec2);
        assertEquals(2, new AliyunProvider(g).records(ACCOUNT, "z1").size());
        assertTrue(g.calls.get(2).uri().getQuery().contains("PageNumber=2"));
        assertTrue(g.calls.get(2).uri().getQuery().contains("DomainName=example.com"));
        var duplicate = new ProviderTest.Fake(page1, page1);
        assertThrows(DnsTransport.Failure.class, () -> new AliyunProvider(duplicate).zones(ACCOUNT));
    }

    @Test
    void listCreateUpdateDeleteAndReadBack() {
        String newRecord = RECORD.replace("192.0.2.1", "192.0.2.9");
        String createRecord = RECORD.replace("\"www\"", "\"@\"").replace("\"A\"", "\"MX\"")
            .replace("192.0.2.1", "mail.example.net").replace("\"Remark\":\"old\"", "\"Priority\":10,\"Remark\":\"\"");
        var f = new ProviderTest.Fake(ZONE, list(RECORD),
            ZONE, CREATED, list(createRecord),
            ZONE, list(RECORD), CREATED, list(newRecord),
            ZONE, list(newRecord), CREATED);
        var p = new AliyunProvider(f);
        p.validate(ACCOUNT);
        assertFalse(p.info().multipleValues());
        assertFalse(p.info().supportsComment());
        var old = p.records(ACCOUNT, "z1").getFirst();
        assertEquals("www.example.com", old.name());
        assertEquals("old", old.comment());
        assertTrue(old.editable());

        var created = p.create(ACCOUNT, "z1", input("@", "MX", List.of("10 mail.example.net"), "", null));
        assertEquals(List.of("10 mail.example.net"), created.values());
        var c = f.calls.get(3);
        assertEquals("AddDomainRecord", c.headers().get("x-acs-action"));
        assertEquals("POST", c.method());
        assertEquals("alidns.aliyuncs.com", c.uri().getHost());
        String q = c.uri().getRawQuery();
        assertTrue(q.contains("DomainName=example.com"));
        assertTrue(q.contains("Priority=10"));
        assertTrue(q.contains("RR=%40"));
        assertTrue(q.contains("Line=default"));
        assertTrue(q.contains("Value=mail.example.net"));
        assertFalse(q.contains("Remark"));
        assertFalse(q.contains("TESTSK"));
        assertFalse(q.contains("TESTAK"));
        assertNotEquals(f.calls.get(0).headers().get("x-acs-signature-nonce"), c.headers().get("x-acs-signature-nonce"));

        var updated = p.update(ACCOUNT, "z1", "r1", update(old.revision()));
        assertEquals(List.of("192.0.2.9"), updated.values());
        assertNotEquals(old.revision(), updated.revision());
        var u = f.calls.get(7);
        assertEquals("UpdateDomainRecord", u.headers().get("x-acs-action"));
        assertTrue(u.uri().getQuery().contains("RecordId=r1"));
        assertFalse(u.uri().getQuery().contains("Remark"));
        p.delete(ACCOUNT, "z1", "r1", updated.revision());
        var d = f.calls.get(11);
        assertEquals("DeleteDomainRecord", d.headers().get("x-acs-action"));
        assertEquals("RecordId=r1", d.uri().getQuery());
        assertTrue(f.replies.isEmpty());
    }

    @Test
    void revisionAndForeignRecordCannotMutate() {
        var f = new ProviderTest.Fake(ZONE, list(RECORD), ZONE, list(RECORD));
        var p = new AliyunProvider(f);
        assertThrows(DnsValidation.DnsConflict.class, () -> p.update(ACCOUNT, "z1", "r1", update("stale")));
        assertThrows(IllegalArgumentException.class, () -> p.delete(ACCOUNT, "z1", "foreign", "revision"));
        assertTrue(f.calls.stream().allMatch(c -> c.headers().get("x-acs-action").startsWith("Describe")));
    }

    @Test
    void advancedDisabledLockedAndRootRecordsReadOnly() {
        List<String> examples = List.of(
            RECORD.replace("\"default\"", "\"cn_mobile\""),
            RECORD.replace("\"Enable\"", "\"Disable\""),
            RECORD.replace("\"Locked\":false", "\"Locked\":true"),
            RECORD.replace("\"LbaStatus\":false", "\"LbaStatus\":true"),
            RECORD.replace("\"Weight\":1", "\"Weight\":2"),
            RECORD.replace("\"www\"", "\"@\"").replace("\"A\"", "\"NS\"").replace("192.0.2.1", "ns.example.net"),
            RECORD.replace("\"A\"", "\"CAA\""));
        for (String advanced : examples) {
            var f = new ProviderTest.Fake(ZONE, list(advanced), ZONE, list(advanced));
            var p = new AliyunProvider(f);
            DnsRecord r = p.records(ACCOUNT, "z1").getFirst();
            assertFalse(r.editable(), advanced);
            assertThrows(IllegalArgumentException.class, () -> p.delete(ACCOUNT, "z1", r.id(), r.revision()));
            assertTrue(f.calls.stream().allMatch(c -> c.headers().get("x-acs-action").startsWith("Describe")));
        }
    }

    @Test
    void readOnlyRemarkAndInvalidMxRejectedBeforeMutation() {
        var f = new ProviderTest.Fake(ZONE, list(RECORD), ZONE, list(RECORD), ZONE, ZONE);
        var p = new AliyunProvider(f);
        var record = p.records(ACCOUNT, "z1").getFirst();
        assertThrows(IllegalArgumentException.class,
            () -> p.update(ACCOUNT, "z1", "r1", input("www", "A", List.of("192.0.2.9"), "changed", record.revision())));
        assertThrows(IllegalArgumentException.class,
            () -> p.create(ACCOUNT, "z1", input("@", "A", List.of("192.0.2.1"), "remark", null)));
        assertThrows(IllegalArgumentException.class,
            () -> p.create(ACCOUNT, "z1", input("@", "MX", List.of("51 mail.example.net"), "", null)));
        assertTrue(f.calls.stream().allMatch(c -> c.headers().get("x-acs-action").startsWith("Describe")));
    }

    @Test
    void vendorErrorsDoNotExposeSecretsOrRemoteMessages() {
        var f = new ProviderTest.Fake("{\"Code\":\"InvalidAccessKey\",\"Message\":\"TESTSK\"}");
        var error = assertThrows(DnsTransport.Failure.class, () -> new AliyunProvider(f).zones(ACCOUNT));
        assertFalse(error.getMessage().contains("TESTSK"));
        assertEquals(502, error.status);
    }

    @Test
    void txtValueUsesRfc3986WithoutAddingQuotes() {
        String txt = "v=spf1 +all * ~ 中文";
        String result = RECORD.replace("\"A\"", "\"TXT\"").replace("192.0.2.1", txt).replace("\"old\"", "\"\"");
        var f = new ProviderTest.Fake(ZONE, CREATED, list(result));
        var p = new AliyunProvider(f);
        assertEquals(List.of(txt), p.create(ACCOUNT, "z1", input("www", "TXT", List.of(txt), "", null)).values());
        assertTrue(f.calls.get(1).uri().getRawQuery().contains("Value=v%3Dspf1%20%2Ball%20%2A%20~%20%E4%B8%AD%E6%96%87"));
    }
    @Test void omittedEmptyArraysAndChangingTotalsDoNotSilentlyTruncate() {
        var empty=new ProviderTest.Fake("{\"TotalCount\":0}");
        assertTrue(new AliyunProvider(empty).zones(ACCOUNT).isEmpty());
        String page1=ZONE.replace("\"TotalCount\":1","\"TotalCount\":2");
        var changed=new ProviderTest.Fake(page1,ZONE.replace("z1","z2"));
        assertThrows(DnsValidation.DnsConflict.class,()->new AliyunProvider(changed).zones(ACCOUNT));
    }
}
