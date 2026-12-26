package top.ilay.dns;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import static top.ilay.dns.Models.*;
@Component
public class ProviderRegistry {
    private final Map<String,DnsProvider> providers;
    public ProviderRegistry(List<DnsProvider> providers) {
        this.providers=providers.stream().collect(Collectors.toUnmodifiableMap(p->p.info().id(), p->p));
    }
    public List<ProviderInfo> list() {return providers.values().stream().map(DnsProvider::info).sorted(java.util.Comparator.comparing(ProviderInfo::id)).toList();}
    public DnsProvider get(String type) {
        var p=providers.get(type);
        if(p==null) throw new IllegalArgumentException("DNS 服务商不受支持");
        return p;
    }
}
