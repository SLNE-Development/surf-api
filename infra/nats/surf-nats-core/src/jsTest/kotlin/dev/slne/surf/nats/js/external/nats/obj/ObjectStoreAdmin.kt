@file:JsModule("@nats-io/obj")

package dev.slne.surf.nats.js.external.nats.obj

import kotlin.js.Promise

internal external interface ObjectStoreAdmin {
    fun status(): Promise<ObjectStoreStatus>
    fun info(name: String): Promise<ObjectInfo?>
    fun link(name: String, meta: ObjectInfo): Promise<ObjectInfo>
}
