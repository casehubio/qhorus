# p2p-no-network-identity-leak

**Summary:** P2P code must not leak network identity (IP addresses, transport addresses) — use DIDs or peer counts only

**Applies to:** `p2p-quarkus/`, `p2p-standalone/`, `p2p-core/` — all P2P module code, health checks, metrics, logging, and error messages

## Rule

P2P code must not expose network transport addresses in any externally visible surface:

1. **Health check responses** must not include `PeerInfo.address` — use DID or peer count only
2. **Metrics labels** must not include IP addresses or transport addresses
3. **Error messages and log statements** must not expose `PeerInfo.address` at INFO level or above (DEBUG/TRACE is acceptable for local troubleshooting)
4. **Relay bridge** must not store IP→DID mappings in a way accessible to other peers
5. **`ChannelTopologyRegistry` and `ChannelEvent`** must not carry transport addresses
6. **`P2PConfig.bind-address`** is transport-specific and must be documented as not applicable for Tor

## Why

The P2P layer must not make Tor support harder by assuming TCP/IP transport. `PeerInfo.address` is a plain String (`.onion` compatible), but exposing it in health checks, metrics, or logs creates coupling to network identity that Tor is designed to hide. An address leak in a health endpoint or metric label defeats the anonymity guarantee even when the transport layer correctly uses Tor.

## Convention

- Identify peers by DID, never by transport address
- Report peer counts in health checks, not peer lists
- `PeerInfo.address` is internal to transport — never surface it beyond connection management
- When logging connection events, use DID at INFO; include address only at DEBUG

Refs: #589, #584, #578
