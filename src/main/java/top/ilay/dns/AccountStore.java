package top.ilay.dns;

import java.nio.charset.StandardCharsets;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Secret;
import static top.ilay.dns.Models.*;

@Component
public class AccountStore {
    static final String STORE = "halo-plugin-dns-manager-accounts";
    private static final ObjectMapper JSON=new ObjectMapper();
    private final ReactiveExtensionClient client;
    private final ProviderRegistry registry;
    public AccountStore(ReactiveExtensionClient client,ProviderRegistry registry){this.client=client;this.registry=registry;}
    private static Map<String,byte[]> data(Secret s) { return s.getData()==null ? new HashMap<>() : new HashMap<>(s.getData()); }
    private static Account decode(byte[] bytes) {
        try {return JSON.readValue(bytes,Account.class);} catch(Exception e) {throw new IllegalStateException("凭据存储无法读取");}
    }
    private static byte[] encode(Account a) {
        try {return JSON.writeValueAsBytes(a);} catch(Exception e) {throw new IllegalStateException("凭据存储写入失败");}
    }
    private static Secret createStore() {
        var secret=new Secret();
        var metadata=new Metadata();metadata.setName(STORE);metadata.setLabels(Map.of("dns-manager.ilay.top/store","accounts"));
        secret.setMetadata(metadata);secret.setType(Secret.SECRET_TYPE_OPAQUE);secret.setData(Map.of());return secret;
    }
    public Mono<List<AccountView>> list() {
        return client.fetch(Secret.class,STORE).map(s -> data(s).values().stream().map(AccountStore::decode)
            .map(Account::view).sorted(Comparator.comparing(AccountView::name)).toList()).defaultIfEmpty(List.of());
    }
    public Mono<Account> get(String id) {
        DnsValidation.id(id);
        return client.fetch(Secret.class,STORE).flatMap(s->Mono.justOrEmpty(data(s).get(id)))
            .map(AccountStore::decode).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"DNS 账户不存在")));
    }
    Account build(String id,AccountInput input,Account old) {
        if(input==null) throw new IllegalArgumentException("需要账户信息");
        String name=DnsValidation.required(input.name(),80,"账户名称");
        String provider=DnsValidation.required(input.provider(),40,"服务商");
        if(old!=null && !old.provider().equals(provider)) throw new IllegalArgumentException("不支持变更服务商，请添加新账户");
        var p=registry.get(provider);
        String ak=empty(input.accessKey()) && old!=null ? old.accessKey():input.accessKey();
        String sk=empty(input.secretKey()) && old!=null ? old.secretKey():input.secretKey();
        var info=p.info();
        String region=empty(input.region())
            ? (old!=null && !empty(old.region()) ? old.region() : info.regionDefault())
            : input.region().strip();
        if(info.accessKeyLabel().isEmpty()) ak="";
        if(info.regionOptions().isEmpty()) region="";
        var a=new Account(id,name,provider,region,ak==null?"":ak.strip(),sk==null?"":sk.strip());
        p.validate(a);return a;
    }
    private static boolean empty(String s) {return s==null || s.isBlank();}
    public Mono<AccountView> add(AccountInput input) {
        String id=UUID.randomUUID().toString();
        Account a=build(id,input,null);
        return client.fetch(Secret.class,STORE)
            .flatMap(s -> {
                var d=data(s);
                if(d.size()>=50) return Mono.error(new IllegalArgumentException("最多配置 50 个 DNS 账户"));
                d.put(id,encode(a));s.setData(d);s.setStringData(null);return client.update(s);
            }).switchIfEmpty(Mono.defer(()->{
                var s=createStore();s.setData(Map.of(id,encode(a)));return client.create(s);
            })).thenReturn(a.view());
    }
    public Mono<AccountView> update(String id,AccountInput input) {
        DnsValidation.id(id);
        return client.fetch(Secret.class,STORE).flatMap(s->{
            var d=data(s);var bytes=d.get(id);
            if(bytes==null) return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"DNS 账户不存在"));
            var a=build(id,input,decode(bytes));d.put(id,encode(a));s.setData(d);s.setStringData(null);
            return client.update(s).thenReturn(a.view());
        }).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"DNS 账户不存在")));
    }
    public Mono<Void> delete(String id) {
        DnsValidation.id(id);
        return client.fetch(Secret.class,STORE).switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"DNS 账户不存在")))
            .flatMap(s->{var d=data(s);if(d.remove(id)==null) return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND,"DNS 账户不存在"));
                s.setData(d);s.setStringData(null);return client.update(s);
            }).then();
    }
}
