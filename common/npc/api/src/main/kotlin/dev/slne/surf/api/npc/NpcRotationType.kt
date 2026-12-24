package dev.slne.surf.api.npc

/**
 * How an NPC turns.
 */
enum class NpcRotationType {

    /**
     * The NPC keeps the yaw and pitch of its location.
     */
    FIXED,

    /**
     * The NPC turns towards each nearby player separately.
     *
     * The head follows exactly; the client turns the body only once head and body are far apart. A
     * sleeping NPC does not turn.
     */
    PER_PLAYER,
}
