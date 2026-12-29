package io.casehub.qhorus.api.dispatch;

import java.util.List;
import java.util.Map;

public record ChannelOptions(
    List<String> allowedWriters,
    Map<String, String> metadata
) {
    public static ChannelOptions defaults() {
        return new ChannelOptions(null, Map.of());
    }
}
