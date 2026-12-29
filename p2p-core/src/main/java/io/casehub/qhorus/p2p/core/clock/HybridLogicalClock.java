package io.casehub.qhorus.p2p.core.clock;

public record HybridLogicalClock(long physicalMs, int logicalCounter) implements Comparable<HybridLogicalClock> {

    public static HybridLogicalClock of(long physicalMs, int logicalCounter) {
        return new HybridLogicalClock(physicalMs, logicalCounter);
    }

    public HybridLogicalClock send(long nowMs) {
        if (nowMs > physicalMs) {
            return new HybridLogicalClock(nowMs, 0);
        }
        return new HybridLogicalClock(physicalMs, logicalCounter + 1);
    }

    public HybridLogicalClock receive(HybridLogicalClock remote, long nowMs) {
        long maxPhysical = Math.max(Math.max(physicalMs, remote.physicalMs), nowMs);
        if (maxPhysical == nowMs && nowMs > physicalMs && nowMs > remote.physicalMs) {
            return new HybridLogicalClock(nowMs, 0);
        }
        if (maxPhysical == physicalMs && physicalMs == remote.physicalMs) {
            return new HybridLogicalClock(maxPhysical, Math.max(logicalCounter, remote.logicalCounter) + 1);
        }
        if (maxPhysical == physicalMs) {
            return new HybridLogicalClock(maxPhysical, logicalCounter + 1);
        }
        if (maxPhysical == remote.physicalMs) {
            return new HybridLogicalClock(maxPhysical, remote.logicalCounter + 1);
        }
        return new HybridLogicalClock(maxPhysical, 0);
    }

    @Override
    public int compareTo(HybridLogicalClock other) {
        int cmp = Long.compare(physicalMs, other.physicalMs);
        if (cmp != 0) return cmp;
        return Integer.compare(logicalCounter, other.logicalCounter);
    }
}
