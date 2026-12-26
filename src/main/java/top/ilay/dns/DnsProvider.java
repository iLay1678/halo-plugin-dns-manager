package top.ilay.dns;

import java.util.List;
import static top.ilay.dns.Models.*;

public interface DnsProvider {
    ProviderInfo info();
    void validate(Account account);
    List<Zone> zones(Account account);
    List<DnsRecord> records(Account account, String zoneId);
    DnsRecord create(Account account, String zoneId, RecordInput request);
    DnsRecord update(Account account, String zoneId, String recordId, RecordInput request);
    void delete(Account account, String zoneId, String recordId, String revision);
}
