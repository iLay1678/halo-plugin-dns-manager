package top.ilay.dns;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RouterFunctions;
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
        allowed.get().uri("/providers").exchange().expectStatus().isOk().expectBody().jsonPath("$[0].id").isEqualTo("cloudflare");
    }
}
