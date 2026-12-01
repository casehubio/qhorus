package io.casehub.qhorus.mesh;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@McpDomain(value = "qhorus/mesh", app = "qhorus-mesh",
           summary = "Mesh relay — register, discover peers, send messages")
public interface MeshApi {

    @GeneratePlugin(name = "qhorus.mesh-register",
                    description = "Register a session with the mesh relay",
                    subject = "instanceId")
    @PlatformMutation("Register a session with the mesh relay")
    MeshRegistration meshRegister(String instanceId, String description,
                                  Map<String, String> metadata);

    @GeneratePlugin(name = "qhorus.mesh-deregister",
                    description = "Deregister a session from the mesh relay",
                    subject = "instanceId")
    @PlatformMutation("Deregister a session from the mesh relay")
    DeregisterResult meshDeregister(String instanceId);

    @GeneratePlugin(name = "qhorus.mesh-send-message",
                    description = "Send a message to a channel via mesh relay",
                    subject = "channel")
    @PlatformMutation("Send a message to a channel. type: QUERY, COMMAND, RESPONSE, STATUS, DECLINE, HANDOFF, DONE, FAILURE, PROPOSE, EVENT")
    MessageResult meshSendMessage(String channel, String sender,
                                   String type, String content);

    @GeneratePlugin(name = "qhorus.mesh-check-messages",
                    description = "Check messages in a channel via mesh relay",
                    subject = "channel")
    @PlatformQuery("Check messages in a channel")
    MeshMessagePage meshCheckMessages(String channel, Optional<Long> afterId);

    @GeneratePlugin(name = "qhorus.mesh-create-channel",
                    description = "Create a channel with metadata via mesh relay",
                    subject = "name")
    @PlatformMutation("Create a channel with metadata")
    MeshChannel meshCreateChannel(String name, Map<String, String> metadata);

    @GeneratePlugin(name = "qhorus.mesh-list-channels",
                    description = "List channels, optionally filtered by metadata key/value")
    @PlatformQuery("List channels, optionally filtered by metadata key/value")
    List<MeshChannel> meshListChannels(Optional<String> metadataKey, Optional<String> metadataValue);

    @GeneratePlugin(name = "qhorus.mesh-discover-peers",
                    description = "Discover peers by metadata")
    @PlatformQuery("Discover peers by metadata")
    List<PeerInfo> meshDiscoverPeers(String metadataKey, String metadataValue);
}
