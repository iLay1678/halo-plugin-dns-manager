package top.ilay.dns;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.reactive.function.server.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.OptimisticLockingFailureException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import static top.ilay.dns.Models.*;

@Component
public class DnsEndpoint implements CustomEndpoint {
    private final ProviderRegistry registry;
    private final AccountStore accounts;
    public DnsEndpoint(ProviderRegistry registry,AccountStore accounts) {this.registry=registry;this.accounts=accounts;}
    @Override public GroupVersion groupVersion() {return new GroupVersion("console.api.dns-manager.ilay.top","v1alpha1");}
    @Override public RouterFunction<ServerResponse> endpoint() {
        return RouterFunctions.route()
            .GET("/providers", r->respond(()->Mono.just(registry.list())))
            .GET("/accounts",r->respond(accounts::list))
            .POST("/accounts",r->respond(()->body(r,AccountInput.class).flatMap(accounts::add)))
            .PUT("/accounts/{account}",r->respond(()->body(r,AccountInput.class).flatMap(in->accounts.update(r.pathVariable("account"),in))))
            .DELETE("/accounts/{account}",r->respond(()->accounts.delete(r.pathVariable("account")).thenReturn(Map.of("removed",true))))
            .GET("/accounts/{account}/zones",r->respond(()->withAccount(r,a->registry.get(a.provider()).zones(a))))
            .GET("/accounts/{account}/zones/{zone}/records",r->respond(()->withAccount(r,a->registry.get(a.provider()).records(a,r.pathVariable("zone")))))
            .POST("/accounts/{account}/zones/{zone}/records",r->respond(()->body(r,RecordInput.class).flatMap(in->
                withAccount(r,a->registry.get(a.provider()).create(a,r.pathVariable("zone"),in)))))
            .PUT("/accounts/{account}/zones/{zone}/records/{record}",r->respond(()->body(r,RecordInput.class).flatMap(in->
                withAccount(r,a->registry.get(a.provider()).update(a,r.pathVariable("zone"),r.pathVariable("record"),in)))))
            .POST("/accounts/{account}/zones/{zone}/records/{record}/delete",r->respond(()->body(r,DeleteInput.class).flatMap(in->
                withAccount(r,a->{registry.get(a.provider()).delete(a,r.pathVariable("zone"),r.pathVariable("record"),in.revision());return Map.of("deleted",true);}))))
            .build();
    }
    static boolean admin(Authentication auth) {
        return auth!=null && auth.isAuthenticated() && auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_super-role"));
    }
    private static Mono<Void> guard() {
        return ReactiveSecurityContextHolder.getContext().flatMap(c->Mono.justOrEmpty(c.getAuthentication())).filter(DnsEndpoint::admin)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN,"仅超级管理员可管理 DNS"))).then();
    }
    private <T> Mono<T> withAccount(ServerRequest r,java.util.function.Function<Account,T> work) {
        return accounts.get(r.pathVariable("account")).flatMap(a->Mono.fromCallable(()->work.apply(a)).subscribeOn(Schedulers.boundedElastic()));
    }
    private static <T> Mono<T> body(ServerRequest r,Class<T> type) {
        return r.bodyToMono(type).switchIfEmpty(Mono.error(new IllegalArgumentException("请求体不能为空")))
            .onErrorMap(e->new IllegalArgumentException("请求数据格式错误"));
    }
    private static Mono<ServerResponse> respond(Supplier<? extends Mono<?>> action) {
        return guard().then(Mono.defer(action)).flatMap(value->ServerResponse.ok()
            .header("Cache-Control","no-store").bodyValue(value))
            .onErrorResume(ResponseStatusException.class,e->error(e.getStatusCode().value(),e.getReason()))
            .onErrorResume(DnsValidation.DnsConflict.class,e->error(409,e.getMessage()))
            .onErrorResume(OptimisticLockingFailureException.class,e->error(409,"配置已变更，请刷新后重试"))
            .onErrorResume(IllegalArgumentException.class,e->error(400,e.getMessage()))
            .onErrorResume(DnsTransport.Failure.class,e->error(e.status==401||e.status==403?403:502,
                e.status==401||e.status==403?"云端认证失败或凭据权限不足":"DNS 服务商请求失败（HTTP "+e.status+"），请刷新确认实际状态后再重试"))
            .onErrorResume(Exception.class,e->error(500,"操作未完成，请刷新确认实际状态"));
    }
    private static Mono<ServerResponse> error(int status,String message) {
        return ServerResponse.status(status).header("Cache-Control","no-store").bodyValue(Map.of("message", message==null?"操作失败":message));
    }
}
