package net.rsprot.protocol.api.encoder

import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.EncoderException
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.protocol.ProtRepository
import net.rsprot.protocol.api.handlers.OutgoingMessageSizeEstimator
import net.rsprot.protocol.api.repositories.MessageEncoderRepositories
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.common.game.outgoing.inv.InventoryObject
import net.rsprot.protocol.game.outgoing.GameServerProtCategory
import net.rsprot.protocol.game.outgoing.LeasedGameMessage
import net.rsprot.protocol.game.outgoing.codec.inv.UpdateInvFullEncoder
import net.rsprot.protocol.game.outgoing.codec.inv.UpdateInvPartialEncoder
import net.rsprot.protocol.game.outgoing.codec.misc.client.PacketGroupStartEncoder
import net.rsprot.protocol.game.outgoing.inv.UpdateInvFull
import net.rsprot.protocol.game.outgoing.inv.UpdateInvPartial
import net.rsprot.protocol.game.outgoing.misc.client.PacketGroupStart
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.internal.client.ClientTypeMap
import net.rsprot.protocol.internal.game.outgoing.inv.internal.InventoryPool
import net.rsprot.protocol.message.codec.outgoing.MessageEncoderRepositoryBuilder
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OutgoingInventoryBufferOwnershipTest {
    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `writing inventory updates releases their buffers`(grouped: Boolean) {
        val channel = createChannel(includePartial = true)
        val pool = InventoryPool.pool
        val active = pool.numActive
        val full = fullInventory()
        val partial = partialInventory()
        try {
            if (grouped) {
                assertTrue(channel.writeOutbound(PacketGroupStart(listOf(full, partial))))
            } else {
                assertTrue(channel.writeOutbound(full, partial))
            }
            assertEquals(active, pool.numActive)
        } finally {
            full.safeRelease()
            partial.safeRelease()
            channel.finishAndReleaseAll()
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a missing encoder releases all resources owned by the write`(grouped: Boolean) {
        val channel = createChannel(includePartial = false)
        val pool = InventoryPool.pool
        val active = pool.numActive
        val partial = partialInventory()
        val unbound = UnboundLeasedMessage()
        val children = if (grouped) listOf(fullInventory(), unbound, partial) else listOf(partial)
        try {
            assertFailsWith<EncoderException> {
                channel.writeOutbound(if (grouped) PacketGroupStart(children) else partial)
            }
            assertEquals(active, pool.numActive)
            if (grouped) {
                assertTrue(unbound.released)
            }
        } finally {
            children.forEach { it.safeRelease() }
            channel.finishAndReleaseAll()
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    private fun createChannel(includePartial: Boolean): EmbeddedChannel {
        val encoders =
            MessageEncoderRepositoryBuilder(ProtRepository.of<GameServerProt>())
                .apply {
                    bind(UpdateInvFullEncoder())
                    bind(PacketGroupStartEncoder())
                    if (includePartial) {
                        bind(UpdateInvPartialEncoder())
                    }
                }.build()
        val repositories =
            MessageEncoderRepositories(
                encoders,
                encoders,
                ClientTypeMap.of(OldSchoolClientType.COUNT, listOf(OldSchoolClientType.DESKTOP to encoders)),
            )
        return EmbeddedChannel(
            object : OutgoingMessageEncoder() {
                override val cipher = NopStreamCipher
                override val repository = encoders
                override val validate = true
                override val estimator = OutgoingMessageSizeEstimator(repositories)
            },
        )
    }

    private fun fullInventory(): UpdateInvFull = UpdateInvFull(1, 1) { InventoryObject.pack(42, 1) }

    private fun partialInventory(): UpdateInvPartial =
        UpdateInvPartial(
            1,
            object : UpdateInvPartial.IndexedObjectProvider(listOf(0).iterator()) {
                override fun provide(slot: Int): Long = InventoryObject.pack(slot, 42, 1)
            },
        )

    private class UnboundLeasedMessage : LeasedGameMessage {
        override val category = GameServerProtCategory.HIGH_PRIORITY_PROT
        var released = false

        override fun safeRelease() {
            released = true
        }
    }
}
