package top.ilay.dns;

import java.util.List;

public final class Models {
    private Models() {}
    public record RegionOption(String value, String label) {}
    public record ProviderInfo(String id, String label, boolean multipleValues, boolean proxy,
                               List<String> types, String accessKeyLabel, String secretLabel, String regionDefault,
                               boolean supportsComment, List<RegionOption> regionOptions) {
        public ProviderInfo(String id, String label, boolean multipleValues, boolean proxy,
                            List<String> types, String accessKeyLabel, String secretLabel, String regionDefault,
                            boolean supportsComment) {
            this(id, label, multipleValues, proxy, types, accessKeyLabel, secretLabel, regionDefault,
                supportsComment, regionDefault.isBlank() ? List.of() : List.of(new RegionOption(regionDefault, regionDefault)));
        }
        public ProviderInfo(String id, String label, boolean multipleValues, boolean proxy,
                            List<String> types, String accessKeyLabel, String secretLabel, String regionDefault) {
            this(id, label, multipleValues, proxy, types, accessKeyLabel, secretLabel, regionDefault, true);
        }
    }
    public record Account(String id, String name, String provider, String region, String accessKey,
                          String secretKey) {
        // Never let record default toString include credentials.
        @Override public String toString() { return "Account[" + id + "," + provider + "]"; }
        AccountView view() { return new AccountView(id, name, provider, region); }
    }
    public record AccountView(String id, String name, String provider, String region) {}
    public record AccountInput(String name, String provider, String region, String accessKey,
                               String secretKey) {
        @Override public String toString() { return "AccountInput[redacted]"; }
    }
    public record Zone(String id, String name, String status) {}
    public record DnsRecord(String id, String name, String type, int ttl, List<String> values,
                            Boolean proxied, String status, String comment, String line,
                            boolean editable, String revision) {}
    public record RecordInput(String name, String type, Integer ttl, List<String> values,
                              Boolean proxied, String comment, String revision) {}
    public record DeleteInput(String revision) {}
}
