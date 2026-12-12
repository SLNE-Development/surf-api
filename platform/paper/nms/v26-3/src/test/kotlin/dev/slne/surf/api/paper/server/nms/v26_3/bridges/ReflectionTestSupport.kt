package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import sun.misc.Unsafe

private val unsafe: Unsafe = Unsafe::class.java.getDeclaredField("theUnsafe")
    .apply { isAccessible = true }
    .get(null) as Unsafe

/**
 * Creates an instance of [T] without running any constructor.
 */
internal inline fun <reified T : Any> allocate(): T = allocate(T::class.java)

/**
 * Creates an instance of [type] without running any constructor.
 */
internal fun <T : Any> allocate(type: Class<T>): T = type.cast(unsafe.allocateInstance(type))

/**
 * Sets the field [name] of [target], searching its superclasses as well.
 *
 * @throws IllegalStateException if no class in the hierarchy declares the field
 */
internal fun setField(target: Any, name: String, value: Any) {
    var type: Class<*>? = target.javaClass

    while (type != null) {
        val field = type.declaredFields.firstOrNull { field -> field.name == name }

        if (field != null) {
            field.isAccessible = true
            field.set(target, value)
            return
        }

        type = type.superclass
    }

    error("No field $name on ${target.javaClass}")
}
