package net.rsprot.protocol.api

import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelOutboundHandlerAdapter
import io.netty.channel.ChannelPromise
import io.netty.channel.embedded.EmbeddedChannel
import net.rsprot.protocol.api.implementation.DefaultGameMessageCounter
import net.rsprot.protocol.common.game.outgoing.inv.InventoryObject
import net.rsprot.protocol.game.outgoing.inv.UpdateInvFull
import net.rsprot.protocol.loginprot.incoming.util.CyclicRedundancyCheckBlock
import net.rsprot.protocol.loginprot.incoming.util.HostPlatformStats
import net.rsprot.protocol.loginprot.incoming.util.LoginBlock
import net.rsprot.protocol.loginprot.incoming.util.LoginClientType
import net.rsprot.protocol.message.OutgoingGameMessage
import net.rsprot.protocol.metrics.impl.NoopNetworkTrafficMonitor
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

    @Test
    fun `a write rejected before encoding releases the inventory update`() {
        val channel = TestChannel()
        channel.pipeline().addLast(
            object : ChannelOutboundHandlerAdapter() {
                override fun write(
                    ctx: ChannelHandlerContext,
                    msg: Any,
                    promise: ChannelPromise,
                ) {
                    promise.setFailure(ClosedChannelException())
                }
            },
        )
        val session = createSession(channel) { ConcurrentLinkedQueue() }
        val full = fullInventory()
        try {
            session.onLoginTransitionComplete()
            session.queue(full)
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

    private fun fullInventory() = UpdateInvFull(1, 1) { InventoryObject.pack(42, 1) }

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
                LoginBlock.Header(226, 0, LoginClientType.DESKTOP.id.toUByte(), 0u, 0u),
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
}
