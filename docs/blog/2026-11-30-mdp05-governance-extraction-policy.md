---
title: "Governance extraction becomes a channel choice"
date: 2026-11-30
author: mdp
entry_type: note
subtype: diary
series: issue-554-governance-extraction-policy
projects:
  - casehubio/qhorus
tags: [governance, channel-policy, speech-act, MCP]
---

# Governance extraction becomes a channel choice

The NLP baseline (#553) detects governance acts in every message. That's the right default — prose is the durable record, and the NLP layer catches what structured declarations miss. But not every channel needs the same extraction stack. A compliance review channel wants agents to declare their governance acts explicitly, with score 1.0 and no inference ambiguity. A freeform collaboration channel just needs the baseline watching for implicit commitments.

This session makes governance extraction a per-channel composable policy. Two layers: the always-on NLP_DETECT baseline, and MCP_STRUCTURED as the first opt-in layer.

## The policyOverrides decision

The first question was where the channel configuration lives. A dedicated `Channel.governanceLayers` field would be type-safe but means a migration, a new record component, builder changes, config bootstrap wiring — the full ceremony for a field that currently has one possible value. The existing `policyOverrides` mechanism (`Map<String, String>` with merge semantics) handles this with zero migration. The key is `governance-layers`, the value is a CSV of layer names. If governance layers grow beyond four or five options, a typed field becomes worthwhile. For now, the lighter touch wins.

## How structured declarations flow

The interesting design question: MCP_STRUCTURED declarations come from the tool boundary (`sendMessage` with `template` and `templateFields` params), but the detection logic lives inside `MessageService.dispatch()`. Without changing `MessageDispatch` — which would affect every dispatch path in the system — the structured declaration needs a side-channel.

A `@RequestScoped` holder bean solves this cleanly. The tool boundary builds a `StructuredDeclaration` record, sets it on the holder, calls dispatch, and clears the holder afterward. `MessageService` reads the holder via a supplier (guarded for `ContextNotActiveException` in background contexts), then passes the declaration to `GovernanceActDetector.detect()` alongside the channel's enabled layers.

The detector runs both paths in a single call. NLP_DETECT always runs. MCP_STRUCTURED produces an advisory with score 1.0 when the layer is enabled and a declaration is present. The structured advisory is placed first in the list — it wins for ledger population because `LedgerWriteService.populateTemplateMatch()` takes the first advisory with `template_name` evidence.

![Governance extraction dispatch flow](images/governance-extraction-flow.svg)

## Mismatch detection for free

When both paths fire on the same message, the detector compares template names. If NLP detects `assignment` but the structured declaration says `review_request`, that's a WARNING advisory with source `governance:mismatch`. This gives NLP_AUDIT-like behaviour without a separate layer — the baseline acts as the consistency checker against the structured path. The comparison is namespace-aware when the structured declaration specifies a namespace, and name-only when it doesn't.

The mismatch cases:

| NLP result | Structured declaration | Outcome |
|-----------|----------------------|---------|
| `assignment` | `assignment` | Both advisories, no mismatch |
| `assignment` | `review_request` | Both advisories + WARNING mismatch |
| unmatched | `assignment` | Structured advisory only |
| `assignment` | (none) | NLP advisory only (baseline) |

## What this opens up

Two layers is enough to test the architecture. CORPUS_MATCH — deterministic matching against the pre-generated variation corpus before LLM inference — is the natural next layer. It raises NLP_DETECT confidence and reduces inference cost for channels that have high governance act density. The composable model means adding it is a new enum value and a detection path, not a redesign.

The deeper question is whether channels will converge on a common extraction stack or diverge significantly. If most production channels end up with `MCP_STRUCTURED` enabled, the policyOverrides approach stays adequate. If different channel types develop genuinely different extraction needs — compliance channels wanting full-stack verification, ephemeral channels wanting baseline-only, operational channels wanting corpus-first — then the typed field and richer configuration start earning their weight.
