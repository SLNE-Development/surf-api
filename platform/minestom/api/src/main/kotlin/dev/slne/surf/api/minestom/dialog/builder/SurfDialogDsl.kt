package dev.slne.surf.api.minestom.dialog.builder

/**
 * Marks the receivers of the dialog builders.
 *
 * A block nested in a dialog builder cannot call the members of an enclosing dialog builder
 * without naming it, so `base { type { } }` fails to compile instead of resolving `type` on the
 * outer receiver.
 */
@Target(AnnotationTarget.CLASS)
@DslMarker
annotation class SurfDialogDsl
