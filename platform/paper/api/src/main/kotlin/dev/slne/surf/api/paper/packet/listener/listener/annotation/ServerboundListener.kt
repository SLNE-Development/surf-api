package dev.slne.surf.api.paper.packet.listener.listener.annotation

import dev.slne.surf.api.paper.nms.NmsUseWithCaution

/**
 * Marks a method of a packet listener that receives the serverbound packets of its first parameter
 * type.
 *
 * A method that throws cancels the packet and the listeners after it do not run. The failure is
 * logged once per listener and packet type.
 */
@NmsUseWithCaution
@Retention(AnnotationRetention.RUNTIME)
annotation class ServerboundListener 
