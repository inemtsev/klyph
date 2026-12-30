package klyph.app

/** Returns stats as if the loop had published one frame with these timings and counts. */
internal fun publishedStats(): FrameStats {
    val stats = FrameStats()
    stats.add(Phase.FIXED_UPDATE.ordinal, 1_250_000)
    stats.add(Phase.UPDATE.ordinal, 300_000)
    stats.add(Phase.LATE_UPDATE.ordinal, 6_000)
    stats.add(Phase.RENDER.ordinal, 2_004_999)
    stats.add(FrameStats.PROPAGATION, 50_000)
    stats.add(FrameStats.EXTRACTION, 400_000)
    stats.add(FrameStats.RECORDING, 123_456)
    stats.entityCount = 1234
    stats.publish(totalNanos = 16_000_000, fixedStepCount = 2, spriteCount = 100_000, drawCallCount = 3, collisionPairCount = 0, particleCount = 0)
    return stats
}
