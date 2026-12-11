package dev.slne.surf.api.core.permission

/**
 * Who holds a permission node while no permission plugin grants or denies it explicitly.
 */
enum class PermissionDefault {

    /**
     * Every player holds the node.
     */
    TRUE,

    /**
     * No player holds the node.
     */
    FALSE,

    /**
     * Only operators hold the node.
     */
    OP,

    /**
     * Every player except operators holds the node.
     */
    NOT_OP,
}
