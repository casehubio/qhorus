package io.casehub.qhorus.api.spi.agents;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.channel.Presence;
import io.casehub.qhorus.api.instance.InstanceInfo;
import io.casehub.qhorus.api.instance.RegisterResponse;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@McpDomain(value = "qhorus/agents", app = "qhorus", summary = "Agent registration, capabilities, and lifecycle in channels")
public interface AgentsApi {

    @GeneratePlugin(name = "qhorus.instances",
                    description = "List registered agent instances, optionally filtered by capability tag")
    @PlatformQuery("List registered agent instances, optionally filtered by capability tag")
    List<InstanceInfo> instances(Optional<String> capability);

    @GeneratePlugin(name = "qhorus.instance",
                    description = "Look up a registered instance by its ID",
                    subject = "instanceId")
    @PlatformQuery("Look up a registered instance by its ID")
    InstanceInfo instance(String instanceId);

    @GeneratePlugin(name = "qhorus.presence", exclude = true)
    @PlatformQuery("Get presence status for a member")
    Presence presence(String memberId);

    @GeneratePlugin(name = "qhorus.channel-presence", exclude = true)
    @PlatformQuery("Get presence status for all members of a channel")
    List<Presence> channelPresence(UUID channelId);

    @GeneratePlugin(name = "qhorus.register-agent",
                    description = "Register an agent instance with capability tags",
                    subject = "instanceId")
    @PlatformMutation("Register an agent instance with capability tags")
    RegisterResponse register(String instanceId, String description,
                              List<String> capabilities, Boolean readOnly);

    @GeneratePlugin(name = "qhorus.deregister-agent",
                    description = "Force-remove an agent instance from the registry",
                    subject = "instanceId")
    @PlatformMutation("Force-remove an agent instance from the registry")
    boolean deregister(String instanceId);

    @GeneratePlugin(name = "qhorus.set-presence",
                    description = "Report presence status heartbeat (ONLINE, AVAILABLE, BUSY)")
    @PlatformMutation("Report presence status heartbeat (ONLINE, AVAILABLE, BUSY)")
    Presence setPresence(String status, Optional<String> statusMessage, Optional<String> memberId);
}
