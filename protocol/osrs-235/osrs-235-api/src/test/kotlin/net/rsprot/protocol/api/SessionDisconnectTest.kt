package net.rsprot.protocol.api

import io.netty.buffer.Unpooled
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelOutboundHandlerAdapter
import io.netty.channel.ChannelPromise
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.util.ReferenceCountUtil
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.protocol.ProtRepository
import net.rsprot.protocol.api.encoder.OutgoingMessageEncoder
import net.rsprot.protocol.api.handlers.OutgoingMessageSizeEstimator
import net.rsprot.protocol.api.implementation.DefaultGameMessageCounter
import net.rsprot.protocol.api.repositories.MessageEncoderRepositories
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.common.game.outgoing.inv.InventoryObject
import net.rsprot.protocol.game.outgoing.codec.inv.UpdateInvFullEncoder
import net.rsprot.protocol.game.outgoing.codec.misc.client.PacketGroupStartEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.PlayerInfoV2Encoder
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoV2Packet
import net.rsprot.protocol.game.outgoing.inv.UpdateInvFull
import net.rsprot.protocol.game.outgoing.misc.client.PacketGroupStart
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.internal.client.ClientTypeMap
import net.rsprot.protocol.loginprot.incoming.util.CyclicRedundancyCheckBlock
import net.rsprot.protocol.loginprot.incoming.util.HostPlatformStats
import net.rsprot.protocol.loginprot.incoming.util.LoginBlock
import net.rsprot.protocol.loginprot.incoming.util.LoginClientType
import net.rsprot.protocol.message.OutgoingGameMessage
import net.rsprot.protocol.message.codec.outgoing.MessageEncoderRepositoryBuilder
import net.rsprot.protocol.metrics.impl.NoopNetworkTrafficMonitor
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetSocketAddress
import java.nio.channels.ClosedChannelException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalUnsignedTypes::class)
class SessionDisconnectTest {
    @Test
    fun `disconnect releases pending inventory updates and invokes a late hook once`() {
        val channel = TestChannel()
        val session = createSession(channel) { ConcurrentLinkedQueue() }
        val full = fullInventory()
        try {
            session.queue(full)
            channel.close()
            session.triggerIdleClosing()

            var hookCalls = 0
            session.setDisconnectionHook { hookCalls++ }
            session.triggerIdleClosing()
            assertEquals(0, full.capacity)
            assertEquals(1, hookCalls)
        } finally {
            channel.finishAndReleaseAll()
        }
    }

    @Test
    fun `queueing an inventory update during disconnect releases its buffer`() {
        val channel = TestChannel()
        lateinit var session: Session<Unit>
        session =
            createSession(channel) {
                object : ConcurrentLinkedQueue<OutgoingGameMessage>() {
                    override fun add(element: OutgoingGameMessage): Boolean {
                        channel.close()
                        session.triggerIdleClosing()
                        return super.add(element)
                    }
                }
            }
        val full = fullInventory()
        try {
            session.queue(full)
            assertEquals(0, full.capacity)
        } finally {
            channel.finishAndReleaseAll()
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a write rejected before encoding releases the inventory update`(grouped: Boolean) {
        val channel = TestChannel()
        channel.pipeline().addLast(RejectingWriteHandler())
        val session = createSession(channel) { ConcurrentLinkedQueue() }
        val full = fullInventory()
        try {
            session.onLoginTransitionComplete()
            session.queue(if (grouped) PacketGroupStart(listOf(full)) else full)
            assertFailsWith<ClosedChannelException> {
                session.flush()
                channel.checkException()
            }
            assertEquals(0, full.capacity)
        } finally {
            full.safeRelease()
            channel.finishAndReleaseAll()
        }
    }

    @ParameterizedTest
    @CsvSource(
        "false, false, false",
        "false, false, true",
        "false, true, false",
        "false, true, true",
        "true, false, false",
        "true, false, true",
        "true, true, false",
        "true, true, true",
    )
    fun `a rejected group releases every child exactly once`(
        mixed: Boolean,
        nested: Boolean,
        afterEncoding: Boolean,
    ) {
        val channel = TestChannel()
        channel.pipeline().addLast(RejectingWriteHandler(failOnFlush = afterEncoding))
        if (afterEncoding) {
            channel.pipeline().addLast(createEncoder())
        }
        val session = createSession(channel) { ConcurrentLinkedQueue() }
        // The second reference belongs to a separate owner and must survive group cleanup.
        val payload = Unpooled.buffer().writeByte(42).retain()
        val playerInfo = PlayerInfoV2Packet(payload)
        val full = if (mixed) fullInventory() else null
        val children = listOfNotNull<OutgoingGameMessage>(playerInfo, full)
        val group = PacketGroupStart(if (nested) listOf(PacketGroupStart(children)) else children)
        try {
            session.onLoginTransitionComplete()
            session.queue(group)
            assertFailsWith<ClosedChannelException> {
                session.flush()
                channel.checkException()
            }
            assertEquals(1, payload.refCnt())
            if (full != null) {
                assertEquals(0, full.capacity)
            }
            group.safeRelease()
            assertEquals(1, payload.refCnt())
        } finally {
            group.safeRelease()
            if (payload.refCnt() > 0) {
                payload.release(payload.refCnt())
            }
            channel.finishAndReleaseAll()
        }
    }

    private fun fullInventory() = UpdateInvFull(1, 1) { InventoryObject.pack(42, 1) }

    @OptIn(ExperimentalStdlibApi::class)
    private fun createEncoder(): OutgoingMessageEncoder {
        val encoders =
            MessageEncoderRepositoryBuilder(ProtRepository.of<GameServerProt>())
                .apply {
                    bind(UpdateInvFullEncoder())
                    bind(PacketGroupStartEncoder())
                    bind(PlayerInfoV2Encoder())
                }.build()
        val repositories =
            MessageEncoderRepositories(
                encoders,
                encoders,
                ClientTypeMap.of(OldSchoolClientType.COUNT, listOf(OldSchoolClientType.DESKTOP to encoders)),
            )
        return object : OutgoingMessageEncoder() {
            override val cipher = NopStreamCipher
            override val repository = encoders
            override val validate = true
            override val estimator = OutgoingMessageSizeEstimator(repositories)
        }
    }

    private fun createSession(
        channel: TestChannel,
        queueProvider: MessageQueueProvider<OutgoingGameMessage>,
    ): Session<Unit> =
        Session(
            NoopNetworkTrafficMonitor,
            channel.pipeline().firstContext(),
            ConcurrentLinkedQueue(),
            queueProvider,
            DefaultGameMessageCounter(),
            emptyMap(),
            emptyList(),
            LoginBlock(
                LoginBlock.Header(235, 0, 0, LoginClientType.DESKTOP.id.toUByte(), 0u, 0u),
                IntArray(4), 0, "test", false, false, 765u, 503u, byteArrayOf(), "", 0, emptyList(),
                HostPlatformStats(
                    0u, 0u, true, 0u, 0u, 0u, 0u, 0u, false, 0u, 0u, 0, 0u,
                    "", "", "", "", 0u, 0u, "", "", 0u, 0u, intArrayOf(), 0, "", "",
                ),
                0u,
                0,
                object : CyclicRedundancyCheckBlock(intArrayOf()) {
                    override fun validate(serverCrc: IntArray): Boolean = true
                },
                Unit,
            ),
            { _, _, failure -> throw failure },
        )

    private class TestChannel : EmbeddedChannel(ChannelInboundHandlerAdapter()) {
        override fun remoteAddress0(): InetSocketAddress = InetSocketAddress("127.0.0.1", 0)
    }

    private class RejectingWriteHandler(
        private val failOnFlush: Boolean = false,
    ) : ChannelOutboundHandlerAdapter() {
        private val pendingWrites = mutableListOf<Pair<Any, ChannelPromise>>()

        override fun write(
            ctx: ChannelHandlerContext,
            msg: Any,
            promise: ChannelPromise,
        ) {
            if (failOnFlush) {
                pendingWrites += msg to promise
            } else {
                reject(msg, promise)
            }
        }

        override fun flush(ctx: ChannelHandlerContext) {
            // This runs after the encoder's finally block has released the original group.
            for ((message, promise) in pendingWrites) {
                reject(message, promise)
            }
            pendingWrites.clear()
            ctx.flush()
        }

        private fun reject(
            message: Any,
            promise: ChannelPromise,
        ) {
            ReferenceCountUtil.release(message)
            promise.setFailure(ClosedChannelException())
        }
    }
}
