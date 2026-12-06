package dev.slne.surf.api.paper.server.nms.v26_1.bridges

import net.minecraft.SharedConstants
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtUtils
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Checks the vehicle NBT bytes that `captureVehicleNbt` hands to `restoreVehicle`.
 */
class VehicleNbtSerializationTest {

    @Test
    fun `serialised tag carries the running data version`() {
        SharedConstants.tryDetectVersion()

        val bytes = serializeTagToBytes(CompoundTag())

        val tag = deserializeTagFromBytes(bytes)
        assertEquals(
            SharedConstants.getCurrentVersion().dataVersion().version,
            NbtUtils.getDataVersion(tag, 0),
        )
    }
}
