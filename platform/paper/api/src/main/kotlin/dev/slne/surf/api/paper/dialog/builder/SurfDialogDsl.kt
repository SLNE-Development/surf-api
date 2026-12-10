package dev.slne.surf.api.paper.dialog.builder

/**
 * Marks the receivers of the dialog builders.
 *
 * A block nested in a dialog builder cannot call the members of an enclosing dialog builder
 * without naming it, so `base { type { } }` fails to compile instead of resolving `type` on the
 * outer receiver. The marker sits on every builder class and on the receiver types of
 * [dev.slne.surf.api.paper.dialog.dialog] and [dev.slne.surf.api.paper.dialog.noticeDialog], whose
 * receiver is Paper's own `DialogRegistryEntry.Builder`.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
@DslMarker
annotation class SurfDialogDsl
