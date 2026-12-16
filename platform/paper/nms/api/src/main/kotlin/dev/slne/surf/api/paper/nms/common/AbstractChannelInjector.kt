package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.messages.CommonComponents
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import io.netty.channel.Channel
import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import io.netty.util.AttributeKey
import io.netty.util.ReferenceCountUtil
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.TextComponent
import org.bukkit.entity.Player
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import java.util.concurrent.ConcurrentHashMap
import dev.slne.surf.api.paper.event.register as registerListener
import dev.slne.surf.api.paper.event.unregister as unregisterListener

@OptIn(NmsUseWithCaution::class)
abstract class AbstractChannelInjector<H : AbstractChannelInjector.AbstractPacketHandler> :
    Listener {
    companion object {
        private val log = logger()

        private val CHANNEL_KEY = Key.key("surf-api", "packet-listener")
        private const val CHANNEL_NAME = "surf_api_packet_listener"

        @InternalSurfApi
        val instance by surfBean<AbstractChannelInjector<*>>()
    }

    private val packetHandlerKey = AttributeKey.newInstance<H>("surf_api_packet_handler")
    private val injectedChannels = ConcurrentHashMap.newKeySet<Channel>()

    @Volatile
    private var isStopped = false

    /**
     * Injects the packet handler into every new channel and registers this listener for [plugin].
     */
    fun register(plugin: Plugin) {
        isStopped = false
        registerChannelInitializeListener(CHANNEL_KEY) { this.getOrInjectPacketHandler(it) }
        registerListener(plugin)
    }

    /**
     * Stops the packet handlers and removes them from their pipelines.
     *
     * Every handler passes packets through untouched from the moment this method disables it. The
     * removal runs on the event loop of each channel, so a packet that is being handled is
     * completed first.
     */
    fun unregister() {
        isStopped = true
        unregisterListener()
        unregisterChannelInitializeListener(CHANNEL_KEY)

        for (channel in injectedChannels) {
            channel.attr(packetHandlerKey).get()?.disable()
        }

        for (channel in injectedChannels) {
            runOnEventLoop(channel) {
                val pipeline = channel.pipeline()

                if (pipeline.get(CHANNEL_NAME) != null) {
                    pipeline.remove(CHANNEL_NAME)
                }
            }
        }

        injectedChannels.clear()
    }

    @Suppress("SameParameterValue")
    protected abstract fun registerChannelInitializeListener(key: Key, listener: (Channel) -> Unit)

    @Suppress("SameParameterValue")
    protected abstract fun unregisterChannelInitializeListener(key: Key)

    protected abstract fun createPacketHandler(): H
    protected abstract fun getNmsChannelHandlerName(): String

    protected fun getOrInjectPacketHandler(channel: Channel): H {
        val handler = createPacketHandler()
        val attr = channel.attr(packetHandlerKey)

        if (!attr.compareAndSet(null, handler)) {
            return attr.get()
        }

        injectedChannels.add(channel)
        channel.closeFuture().addListener { injectedChannels.remove(channel) }

        if (isStopped) {
            handler.disable()
        }

        runOnEventLoop(channel) {
            with(channel.pipeline()) {
                if (!handler.isDisabled && get(CHANNEL_NAME) == null) {
                    addBefore(getNmsChannelHandlerName(), CHANNEL_NAME, handler)
                }
            }
        }

        return handler
    }

    private inline fun runOnEventLoop(channel: Channel, crossinline command: () -> Unit) {
        with(channel.eventLoop()) {
            if (inEventLoop()) {
                command()
            } else {
                execute { command() }
            }
        }
    }

    protected fun createFailedToInjectPacketListenerDisconnectReason(): TextComponent {
        return CommonComponents.renderDisconnectMessage(
            disconnectReason = "FAILED TO INJECT PACKET LISTENER",
            suggestHelp = {
                error(
                    "Dein Profil ist nicht authentifiziert, daher können wir den Paket-Listener " +
                        "nicht einbinden. Dies ist wahrscheinlich ein Problem mit deiner Verbindung " +
                        "zu den Authentifizierungsservern von Mojang.",
                )
            },
            issue = true,
        )
    }

    @OptIn(NmsUseWithCaution::class)
    abstract class AbstractPacketHandler(
        private val packetBridgeHandler: NmsPacketBridgeHandler,
        private val bridge: InternalNmsBridge,
        private val packetListenerApi: InternalPacketListenerApiBridge,
        private val packetHandlers: PacketHandlerRegistry,
    ) : ChannelDuplexHandler() {
        companion object {
            val NO_CONNECTION_SENTINEL = Any()
        }

        @Volatile
        internal var isDisabled = false
            private set

        internal fun disable() {
            isDisabled = true
        }

        @OptIn(NmsUseWithCaution::class)
        override fun write(
            ctx: ChannelHandlerContext,
            msg: Any,
            promise: ChannelPromise,
        ) { // server -> client
            handlePacket(
                originalMsg = msg,
                direction = PacketDirection.CLIENTBOUND,
                passthrough = { super.write(ctx, it, promise) },
                drop = {
                    ReferenceCountUtil.release(it)
                    promise.trySuccess()
                },
                nmsHandler = packetListenerApi::handleClientboundPacket,
                bridgeHandler = ::handleClientboundPacketFromBridge,
                isFailClosed = false,
            )
        }

        @OptIn(NmsUseWithCaution::class)
        override fun channelRead(ctx: ChannelHandlerContext, msg: Any) { // client -> server
            handlePacket(
                originalMsg = msg,
                direction = PacketDirection.SERVERBOUND,
                passthrough = { super.channelRead(ctx, it) },
                drop = { ReferenceCountUtil.release(it) },
                nmsHandler = packetListenerApi::handleServerboundPacket,
                bridgeHandler = ::handleServerboundPacketFromBridge,
                isFailClosed = true,
            )
        }

        protected abstract fun isPacket(msg: Any): Boolean
        protected abstract fun getPlayerFromConnection(): Any?
        protected abstract fun getBukkitPlayer(player: Any?): Player?

        /**
         * Runs the old-API listeners, then the [packetHandlers], on [originalMsg] and passes the
         * surviving packet on.
         *
         * A handler that returns `null` cancels the packet: [drop] receives it. When a handler
         * throws, the failure is logged and the packet is cancelled if [isFailClosed] is set, and
         * passed on otherwise. A disabled handler and a connection without an attached listener
         * pass every packet through undispatched.
         */
        private inline fun handlePacket(
            originalMsg: Any,
            direction: PacketDirection,
            passthrough: (Any) -> Unit,
            drop: (Any) -> Unit,
            nmsHandler: (packet: Any, serverPlayer: Any?) -> Any?,
            bridgeHandler: (player: Player?, packet: Any) -> Any?,
            isFailClosed: Boolean,
        ) {
            var msg = originalMsg

            if (isDisabled || !isPacket(msg)) {
                passthrough(msg)

                return
            }

            val player = getPlayerFromConnection()

            if (player === NO_CONNECTION_SENTINEL) {
                passthrough(msg)

                return
            }

            try {
                msg = nmsHandler(msg, player) ?: return drop(msg)

                val bukkitPlayer = getBukkitPlayer(player)

                msg = bridgeHandler(bukkitPlayer, msg) ?: return drop(msg)
                msg = packetHandlers.dispatch(
                    direction = direction,
                    packet = msg,
                    serverPlayer = player,
                    player = bukkitPlayer,
                ) ?: return drop(msg)
                passthrough(msg)
            } catch (outOfMemoryError: OutOfMemoryError) {
                throw outOfMemoryError
            } catch (t: Throwable) {
                log.atSevere()
                    .withCause(t)
                    .log("Failed to handle packet")

                if (isFailClosed) {
                    drop(msg)
                } else {
                    passthrough(msg)
                }
            }
        }

        @OptIn(NmsUseWithCaution::class)
        fun handleServerboundPacketFromBridge(
            player: Player?,
            packet: Any,
        ): Any? {
            val apiPacket = packetBridgeHandler.wrapServerboundPacket(packet)

            if (apiPacket != null) {
                val resultApi = this.bridge.handleServerboundPacket(
                    apiPacket,
                    player,
                )

                if (resultApi != null) {
                    return packetBridgeHandler.unwrapPacket(resultApi)
                }
            } else {
                return packet
            }

            return null
        }

        fun handleClientboundPacketFromBridge(
            player: Player?,
            packet: Any,
        ): Any? {
            val apiPacket = packetBridgeHandler.wrapClientboundPacket(packet)

            if (apiPacket != null) {
                val resultApi = this.bridge.handleClientboundPacket(
                    apiPacket,
                    player,
                )

                if (resultApi != null) {
                    return packetBridgeHandler.unwrapPacket(resultApi)
                }
            } else {
                return packet
            }

            return null
        }
    }
}

