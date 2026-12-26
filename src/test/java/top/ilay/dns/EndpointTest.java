package top.ilay.dns;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.test.web.reactive.server.WebTestClient;
import static org.junit.jupiter.api.Assertions.*;

class EndpointTest {
    @Test void providerEndpointRequiresAndAcceptsSuperAdmin() {
        var registry=new ProviderRegistry(List.of(new CloudflareProvider(new ProviderTest.Fake())));
        var endpoint=new DnsEndpoint(registry,null);
        var unauth=WebTestClient.bindToRouterFunction(endpoint.endpoint()).build();
        unauth.get().uri("/providers").exchange().expectStatus().isForbidden();
        var other=new UsernamePasswordAuthenticationToken("editor","x",List.of(new SimpleGrantedAuthority("ROLE_editor")));
        var denied=WebTestClient.bindToRouterFunction(endpoint.endpoint()).webFilter((exchange,chain)->
            chain.filter(exchange).contextWrite(ReactiveSecurityContextHolder.withAuthentication(other))).build();
        denied.get().uri("/providers").exchange().expectStatus().isForbidden();
        denied.post().uri("/accounts").bodyValue("{}").exchange().expectStatus().isForbidden();
        var admin=new UsernamePasswordAuthenticationToken("admin","x",List.of(new SimpleGrantedAuthority("ROLE_super-role")));
        var allowed=WebTestClient.bindToRouterFunction(endpoint.endpoint()).webFilter((exchange,chain)->
            chain.filter(exchange).contextWrite(ReactiveSecurityContextHolder.withAuthentication(admin))).build();
        var providers=allowed.get().uri("/providers").exchange().expectStatus().isOk().expectBody()
            .returnResult().getResponseBody();
        assertEquals("cloudflare",ProviderTest.j(new String(providers,java.nio.charset.StandardCharsets.UTF_8)).get(0).path("id").asText());
    }
    @Test void registryListsFourProvidersAndRoutesRequestsByAccount() {
        var cf=new ProviderTest.Fake(ProviderTest.CF_ZONE);
        var hw=new ProviderTest.Fake(ProviderTest.HW_ZONE);
        var ali=new ProviderTest.Fake("""
            {"Domains":{"Domain":[{"DomainId":"ali-z","DomainName":"ali.example.com","InstanceExpired":false}]},"TotalCount":1}
            """);
        var tc=new ProviderTest.Fake("""
            {"Response":{"RequestId":"test", "DomainList":[{"DomainId":123,"Name":"tc.example.com","Status":"ENABLE"}],
            "DomainCountInfo":{"DomainTotal":1}}}
            """);
        var registry=new ProviderRegistry(List.of(new CloudflareProvider(cf),new HuaweiProvider(hw),
            new AliyunProvider(ali),new TencentProvider(tc)));
        var map=java.util.Map.of(
            "cf",ProviderTest.CF, "hw",ProviderTest.HW,
            "ali",new Models.Account("ali","Ali","aliyun","","DUMMYAK","DUMMYSK"),
            "tc",new Models.Account("tc","TC","tencentcloud","","DUMMYAK","DUMMYSK"));
        var accounts=new AccountStore(null,registry) {
            @Override public reactor.core.publisher.Mono<Models.Account> get(String id) {
                return reactor.core.publisher.Mono.justOrEmpty(map.get(id));
            }
        };
        var endpoint=new DnsEndpoint(registry,accounts);
        var admin=new UsernamePasswordAuthenticationToken("admin","x",List.of(new SimpleGrantedAuthority("ROLE_super-role")));
        var allowed=WebTestClient.bindToRouterFunction(endpoint.endpoint()).webFilter((exchange,chain)->
            chain.filter(exchange).contextWrite(ReactiveSecurityContextHolder.withAuthentication(admin))).build();
        var providerBytes=allowed.get().uri("/providers").exchange().expectStatus().isOk().expectBody()
            .returnResult().getResponseBody();
        var providers=ProviderTest.j(new String(providerBytes,java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(4,providers.size());
        assertEquals("aliyun",providers.get(0).path("id").asText());
        assertFalse(providers.get(0).path("supportsComment").asBoolean(true));
        assertEquals("tencentcloud",providers.get(3).path("id").asText());
        assertEquals("huaweicloud",providers.get(2).path("id").asText());
        var options=providers.get(2).path("regionOptions");
        assertEquals("cn-north-4",options.get(0).path("value").asText());
        assertEquals("ap-southeast-3",options.get(1).path("value").asText());
        assertTrue(providers.get(3).path("regionOptions").isEmpty());
        for (var entry:java.util.Map.of("cf","example.com","hw","example.com",
             "ali","ali.example.com","tc","tc.example.com").entrySet()) {
            var bytes=allowed.get().uri("/accounts/"+entry.getKey()+"/zones").exchange().expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
            assertEquals(entry.getValue(),ProviderTest.j(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).get(0).path("name").asText());
        }
        assertEquals("alidns.aliyuncs.com",ali.calls.getFirst().uri().getHost());
        assertEquals("dnspod.tencentcloudapi.com",tc.calls.getFirst().uri().getHost());
        assertEquals("dns.cn-north-4.myhuaweicloud.com",hw.calls.getFirst().uri().getHost());
        assertEquals("api.cloudflare.com",cf.calls.getFirst().uri().getHost());
        // New providers never store irrelevant region; credentials still never appear in account summaries.
        var account=accounts.build("tc",new Models.AccountInput("TC","tencentcloud","cn-north-4","DUMMYAK","DUMMYSK"),null);
        assertEquals("",account.region());
        assertFalse(account.view().toString().contains("DUMMY"));
    }
}
