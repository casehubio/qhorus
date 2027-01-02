package io.casehub.qhorus.p2p.trust.federation;

public record VouchedDid(String did, double seed, byte[] voucherPublicKey, byte[] signature) {}
