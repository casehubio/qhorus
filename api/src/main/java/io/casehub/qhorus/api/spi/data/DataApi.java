package io.casehub.qhorus.api.spi.data;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.api.mcp.McpDomain;
import io.casehub.platform.api.mcp.PlatformMutation;
import io.casehub.platform.api.mcp.PlatformQuery;
import io.casehub.qhorus.api.data.SharedData;
import io.casehub.qhorus.api.message.ArtefactRef;

import java.util.List;
import java.util.UUID;

@McpDomain(value = "qhorus/data", app = "qhorus", summary = "Channel data management — attachments, schemas, queries")
public interface DataApi {

    @GeneratePlugin(name = "qhorus.artefact",
                    description = "Retrieve a shared artefact by key or UUID",
                    subject = "key")
    @PlatformQuery("Retrieve a shared artefact by key or UUID")
    SharedData artefact(String key, UUID id);

    @GeneratePlugin(name = "qhorus.artefact-refs", exclude = true)
    @PlatformQuery("Get artefact references attached to a message")
    List<ArtefactRef> artefactRefs(Long messageId);

    @GeneratePlugin(name = "qhorus.artefacts",
                    description = "List all artefacts with metadata")
    @PlatformQuery("List all artefacts with metadata")
    List<SharedData> artefacts();

    @GeneratePlugin(name = "qhorus.is-gc-eligible", exclude = true)
    @PlatformQuery("Check if an artefact is eligible for garbage collection")
    boolean isGcEligible(UUID artefactId);

    @GeneratePlugin(name = "qhorus.share-artefact",
                    description = "Store a shared artefact by key",
                    subject = "key")
    @PlatformMutation("Store a shared artefact by key")
    SharedData shareArtefact(String key, String description, String createdBy, String content);

    @GeneratePlugin(name = "qhorus.begin-artefact",
                    description = "Begin a chunked artefact upload",
                    subject = "key")
    @PlatformMutation("Begin a chunked artefact upload")
    SharedData beginArtefact(String key, String description, String createdBy, String content);

    @GeneratePlugin(name = "qhorus.append-chunk",
                    description = "Append a chunk to an in-progress artefact upload",
                    subject = "key")
    @PlatformMutation("Append a chunk to an in-progress artefact upload")
    SharedData appendChunk(String key, String content);

    @GeneratePlugin(name = "qhorus.finalize-artefact",
                    description = "Finalize a chunked artefact upload",
                    subject = "key")
    @PlatformMutation("Finalize a chunked artefact upload")
    SharedData finalizeArtefact(String key, String content);

    @GeneratePlugin(name = "qhorus.claim-artefact",
                    description = "Manually claim an artefact reference",
                    subject = "artefactId")
    @PlatformMutation("Manually claim an artefact reference")
    SharedData claimArtefact(UUID artefactId, UUID instanceId);

    @GeneratePlugin(name = "qhorus.release-artefact",
                    description = "Release an artefact claim",
                    subject = "artefactId")
    @PlatformMutation("Release an artefact claim")
    SharedData releaseArtefact(UUID artefactId, UUID instanceId);

    @GeneratePlugin(name = "qhorus.revoke-artefact",
                    description = "Force-delete a shared artefact and release all claims",
                    subject = "artefactId")
    @PlatformMutation("Force-delete a shared artefact and release all claims")
    boolean revokeArtefact(UUID artefactId);
}
