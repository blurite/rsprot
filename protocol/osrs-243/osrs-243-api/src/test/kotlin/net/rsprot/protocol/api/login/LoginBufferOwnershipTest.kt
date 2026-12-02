package net.rsprot.protocol.api.login

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.ChannelHandler
import io.netty.channel.embedded.EmbeddedChannel
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.compression.HuffmanCodec
import net.rsprot.compression.provider.DefaultHuffmanCodecProvider
import net.rsprot.crypto.rsa.RsaKeyPair
import net.rsprot.crypto.xtea.XteaKey
import net.rsprot.protocol.api.AbstractNetworkServiceFactory
import net.rsprot.protocol.api.GameConnectionHandler
import net.rsprot.protocol.api.handlers.ExceptionHandlers
import net.rsprot.protocol.api.js5.Js5GroupProvider
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.common.loginprot.incoming.prot.LoginClientProt
import net.rsprot.protocol.loginprot.incoming.GameLogin
import net.rsprot.protocol.loginprot.incoming.GameReconnect
import net.rsprot.protocol.loginprot.incoming.util.AuthenticationType
import net.rsprot.protocol.loginprot.incoming.util.LoginBlock
import net.rsprot.protocol.message.codec.incoming.provider.GameMessageConsumerRepositoryProvider
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.math.BigInteger
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

@OptIn(ExperimentalUnsignedTypes::class)
class LoginBufferOwnershipTest {
    @ParameterizedTest
    @EnumSource(value = LoginClientProt::class, names = ["GAMELOGIN", "GAMERECONNECT"])
    fun `rejecting a game packet before the handshake releases its payload`(prot: LoginClientProt) {
        val errors = mutableListOf<Throwable>()
        val service = TestNetworkServiceFactory(errors).build()
        val channel = LoginTestChannel(LoginChannelHandler(service))
        val decoder = service.decoderRepositories.loginMessageDecoderRepository.getDecoder(prot.opcode)
        val input = Unpooled.directBuffer().writeByte(0)
        val message =
            try {
                decoder.decode(input.toJagByteBuf())
            } finally {
                input.release()
            }
        val buffer =
            when (message) {
                is GameLogin -> message.buffer.buffer
                is GameReconnect -> message.buffer.buffer
                else -> error("Expected a game login or reconnect")
            }
        try {
            channel.writeInbound(message)
            assertFalse(channel.isOpen)
            assertIs<IllegalStateException>(errors.single())
            assertEquals(0, buffer.refCnt())
        } finally {
            channel.finishAndReleaseAll()
            releaseIfNeeded(buffer)
        }
    }

    private fun releaseIfNeeded(buffer: ByteBuf) {
        if (buffer.refCnt() > 0) {
            buffer.release()
        }
    }

    private class LoginTestChannel(handler: ChannelHandler) : EmbeddedChannel(handler) {
        override fun remoteAddress0(): InetSocketAddress = InetSocketAddress("127.0.0.1", 0)
    }

    private class TestNetworkServiceFactory(
        private val errors: MutableList<Throwable>,
    ) : AbstractNetworkServiceFactory<Unit>() {
        override val ports = emptyList<Int>()
        override val supportedClientTypes = listOf(OldSchoolClientType.DESKTOP)

        override fun getRsaKeyPair(): RsaKeyPair = RsaKeyPair(BigInteger.ONE, BigInteger.valueOf(257))

        override fun getHuffmanCodecProvider(): DefaultHuffmanCodecProvider {
            val buffer = Unpooled.wrappedBuffer(ByteArray(256) { 8 })
            return try {
                DefaultHuffmanCodecProvider(HuffmanCodec.create(buffer))
            } finally {
                buffer.release()
            }
        }

        override fun getJs5GroupProvider(): Js5GroupProvider = Js5GroupProvider { _, _ -> null }

        override fun getGameMessageConsumerRepositoryProvider(): GameMessageConsumerRepositoryProvider<Unit> =
            GameMessageConsumerRepositoryProvider { error("Unexpected game message") }

        override fun getGameConnectionHandler(): GameConnectionHandler<Unit> =
            object : GameConnectionHandler<Unit> {
                override fun onLogin(
                    responseHandler: GameLoginResponseHandler<Unit>,
                    block: LoginBlock<AuthenticationType>,
                ) {
                    error("Unexpected successful login")
                }

                override fun onReconnect(
                    responseHandler: GameLoginResponseHandler<Unit>,
                    block: LoginBlock<XteaKey>,
                ) {
                    error("Unexpected successful reconnect")
                }
            }

        override fun getExceptionHandlers(): ExceptionHandlers<Unit> =
            ExceptionHandlers(
                { _, cause -> errors.add(cause) },
            )
    }
}
