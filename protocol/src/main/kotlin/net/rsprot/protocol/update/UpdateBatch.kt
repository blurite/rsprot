package net.rsprot.protocol.update

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.rsprot.buffer.bitbuffer.BitBuf
import net.rsprot.buffer.bitbuffer.UnsafeLongBackedBitBuf
import net.rsprot.buffer.bitbuffer.toBitBuf
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Update encoding policy, fixed when the first protocol is created. */
public enum class UpdateBackend {
    CPU,
    SIMD,
    GPU,
    ;

    public companion object {
        @JvmField
        public val selected: UpdateBackend =
            valueOf(System.getProperty("net.rsprot.updateBackend", "cpu").uppercase())

        /** Resolve native support before allocating avatars or advancing a tick. */
        @JvmField
        public val implementation: String =
            when (selected) {
                CPU -> "Kotlin"
                SIMD -> NativeUpdates.initialize(false)
                GPU -> NativeUpdates.initialize(true)
            }
    }
}

private object NativeUpdates {
    init {
        NativeUpdateLibrary.load(UpdateBackend.selected == UpdateBackend.GPU)
    }

    external fun initialize(gpu: Boolean): String

    external fun pack(
        fields: ByteBuffer,
        count: Int,
        result: ByteBuffer,
        bytes: Int,
    )

    external fun render(
        input: ByteBuffer,
        bytes: Int,
        rows: Int,
        frame: Int,
    ): ByteBuffer

    external fun residentV4(
        input: ByteBuffer,
        bytes: Int,
        players: Int,
        npcs: Int,
        seed: ByteBuffer?,
        slot: Int,
    ): ByteBuffer

    external fun beginSimdV4(
        input: ByteBuffer,
        bytes: Int,
        seed: ByteBuffer?,
        slot: Int,
    ): Boolean

    external fun renderSimd(
        start: Int,
        end: Int,
    )

    external fun simdFrame(
        slot: Int,
        npcs: Boolean,
    ): ByteBuffer

    external fun npcFrame(slot: Int): ByteBuffer

    external fun submit(
        input: ByteBuffer,
        rows: Int,
        result: ByteBuffer,
    )
}

/**
 * A batch belongs to the communication thread. Workers own their bit writers until close.
 * Standard codecs only append. A codec which reads or seeks materializes its prefix first.
 */
public class UpdateBatch {
    /**
     * Each observer gets an independent Netty reader index, even when the payload
     * is shared. A retained packet pins this entire frame until the send completes.
     * Views own one permanent reference and each publication transfers one more.
     */
    public class MappedPackets internal constructor() {
        private val views = arrayOfNulls<ByteBuf>(4096)
        private val offsets = IntArray(4096)
        internal lateinit var output: ByteBuffer
        internal var publishing = false

        private fun header(index: Int): Int = (index - 1) * 16

        private fun membership(index: Int): Int = 2048 * 16 + (index - 1) * 512

        public fun count(index: Int): Int = output.getInt(header(index) + 4)

        internal lateinit var indices: java.nio.ShortBuffer

        public fun copyMembers(
            index: Int,
            destination: ShortArray,
            count: Int,
        ) {
            check(publishing && count in 0..149)
            indices.position(membership(index) / 2)
            indices.get(destination, 0, count)
        }

        public fun member(
            index: Int,
            position: Int,
        ): Int = output.getShort(membership(index) + position * 2).toInt() and 65535

        public fun playerChanges(index: Int): Int = output.getInt(header(index) + 8)

        public fun stationaryChanges(index: Int): Int = output.getInt(header(index) + 12)

        public fun npcChanges(
            index: Int,
            word: Int,
            additions: Boolean,
        ): Long = output.getLong(membership(index) + (if (additions) 344 else 320) + word * 8)

        public fun playerBits(
            index: Int,
            word: Int,
        ): Long = output.getLong(membership(index) + word * 8)

        public fun npcListChanged(index: Int): Boolean = output.getInt(header(index) + 8) != 0

        public fun stationary(
            index: Int,
            word: Int,
        ): Long = output.getLong(membership(index) + 256 + word * 8)

        public fun valid(
            index: Int,
            capacity: Int,
        ): Boolean = output.getInt(header(index)) in 1..29000 && count(index) in 0..capacity

        public fun residentPacket(index: Int): ByteBuf {
            check(publishing)
            return lease(index, 2048 * 528 + (index - 1) * 40064, output.getInt(header(index)), 40000)
        }

        public val uploadBytes: Int get() = output.getInt(4095 * 4)

        internal fun available(): Boolean {
            if (publishing) return false
            for (view in views) if (view != null && view.refCnt() > 1) return false
            return true
        }

        public fun packet(
            slot: Int,
            row: Int,
        ): ByteBuf {
            check(publishing)
            val length = output.getInt(row * 4)
            val start = 16384 + row * 8192
            return lease(slot, start, length, 8192)
        }

        private fun lease(
            slot: Int,
            start: Int,
            length: Int,
            capacity: Int,
        ): ByteBuf {
            var view = views[slot]
            if (view == null || view.refCnt() == 0 || offsets[slot] != start) {
                if (view != null && view.refCnt() > 0) view.release()
                val bytes = output.clear().position(start).limit(start + capacity).slice().also { output.clear() }
                view = Unpooled.wrappedBuffer(bytes).asReadOnly()
                offsets[slot] = start
                views[slot] = view
            }
            return checkNotNull(view).setIndex(0, length).retain()
        }
    }

    public companion object {
        private val frames = Array(2) { MappedPackets() }
        private val playerFrames = Array(2) { MappedPackets() }
        private val npcFrames = Array(2) { MappedPackets() }
        private var owner: Any? = null

        /**
         * Serialize history import, submission and validation across protocol instances.
         * The token has no back-reference to the server. Only a published frame may be
         * the predecessor of the next tick. In-flight Netty sends pin the output pair.
         */
        public fun resident(
            token: Any,
            reset: Boolean,
            input: ByteBuffer,
            dispatch: ((Int, Int) -> Unit) -> Unit,
            prepare: (Boolean) -> Int,
            seed: () -> ByteBuffer,
            publish: (MappedPackets, MappedPackets) -> Boolean,
        ): Boolean {
            check(UpdateBackend.selected != UpdateBackend.CPU)
            synchronized(NativeUpdates) {
                val slot =
                    playerFrames.indices.firstOrNull { playerFrames[it].available() && npcFrames[it].available() }
                        ?: return false
                val fresh = reset || owner !== token
                owner = null
                val bytes = prepare(fresh)
                if (bytes <= 0) return false
                val history = if (fresh) seed() else null
                val players = playerFrames[slot]
                val npcs = npcFrames[slot]
                if (UpdateBackend.selected == UpdateBackend.SIMD) {
                    if (!NativeUpdates.beginSimdV4(input, bytes, history, slot)) return false
                    dispatch(NativeUpdates::renderSimd)
                    players.output =
                        NativeUpdates.simdFrame(slot, false).asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                    npcs.output =
                        NativeUpdates.simdFrame(slot, true).asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                } else {
                    players.output =
                        NativeUpdates.residentV4(input, bytes, input.getInt(0), input.getInt(4), history, slot)
                            .asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                    npcs.output = NativeUpdates.npcFrame(slot).asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                }
                npcs.indices = npcs.output.asShortBuffer()
                players.publishing = true
                npcs.publishing = true
                try {
                    if (!publish(players, npcs)) return false
                    owner = token
                    return true
                } finally {
                    players.publishing = false
                    npcs.publishing = false
                }
            }
        }

        /** Keep the ordinary packet writer available when both mapped frames are in flight. */
        public fun render(
            input: ByteBuffer,
            bytes: Int,
            rows: Int,
            publish: (MappedPackets) -> Unit,
        ): Boolean {
            check(UpdateBackend.selected == UpdateBackend.GPU)
            synchronized(NativeUpdates) {
                val slot = frames.indexOfFirst { it.available() }
                if (slot < 0) return false
                val frame = frames[slot]
                frame.output =
                    NativeUpdates.render(input, bytes, rows, slot).asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                for (row in 0 until rows) {
                    if (frame.output.getInt(row * 4) !in 1..8192) return false
                }
                frame.publishing = true
                try {
                    publish(frame)
                } finally {
                    frame.publishing = false
                }
                return true
            }
        }
    }

    private val gpu = if (UpdateBackend.selected == UpdateBackend.GPU) GpuRows() else null

    public fun writer(buffer: ByteBuf): BitBuf =
        when (UpdateBackend.selected) {
            UpdateBackend.CPU -> WordWriter(buffer)
            UpdateBackend.SIMD -> FieldWriter(buffer, null)
            UpdateBackend.GPU -> FieldWriter(buffer, gpu)
        }

    /** Join all worker tasks before calling this, and finish before publishing packets. */
    public fun finish() {
        gpu?.finish()
    }

    public fun discard() {
        gpu?.clear()
    }
}

private abstract class UpdateWriter(buffer: ByteBuf) : BitBuf(buffer) {
    private var cursor = writerIndex
    private var direct: BitBuf? = null

    protected abstract fun append(
        count: Int,
        value: Int,
    )

    protected abstract fun commit()

    protected open fun synchronize() = Unit

    private fun materialize(): BitBuf {
        val existing = direct
        if (existing != null) return existing
        val target = buffer.toBitBuf()
        // Flush the prefix as a complete byte, then restore the caller's bit position.
        val saved = writerIndex
        writerIndex = cursor
        val padding = -cursor and 7
        if (padding != 0) append(padding, 0)
        writerIndex += padding
        commit()
        synchronize()
        writerIndex = saved
        direct = target
        return target
    }

    override fun gBits(count: Int): Int {
        val bits = materialize()
        bits.readerIndex(0).writerIndex(writerIndex)
        bits.readerIndex(readerIndex)
        return bits.gBits(count).also { readerIndex = bits.readerIndex() }
    }

    override fun pBits(
        count: Int,
        value: Int,
    ) {
        require(count in 1..32 && isWritable(count))
        if (direct != null || cursor != writerIndex) {
            materialize().readerIndex(0).writerIndex(writerIndex).pBits(count, value)
        } else {
            append(count, value and (-1 ushr (32 - count)))
        }
        writerIndex += count
        cursor = writerIndex
    }

    override fun pBits(src: UnsafeLongBackedBitBuf) {
        val count = src.readableBits()
        if (count == 0) return
        val value = src.gBitsLong(src.readerIndex(), count)
        if (count > 32) pBits(count - 32, (value ushr 32).toInt())
        pBits(minOf(count, 32), value.toInt())
    }

    override fun close() {
        if (cursor != writerIndex && direct == null) materialize()
        super.close()
        if (direct == null) commit()
    }
}

/** Keep unfinished bits in a register, writing each complete word only once. */
private class WordWriter(buffer: ByteBuf) : UpdateWriter(buffer) {
    private var pending = 0L
    private var used = 0
    private var offset = buffer.writerIndex()

    override fun append(
        count: Int,
        value: Int,
    ) {
        pending = (pending shl count) or (value.toLong() and 0xFFFFFFFFL)
        used += count
        if (used >= 32) {
            used -= 32
            buffer.setInt(offset, (pending ushr used).toInt())
            offset += 4
        }
    }

    override fun commit() {
        while (used > 0) {
            used -= 8
            buffer.setByte(offset++, (pending ushr used).toInt())
        }
    }
}

private fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

private class Scratch {
    var busy = false
    val fields = direct(8192 * 8)
    val result = direct(8192)
}

private class FieldWriter(
    buffer: ByteBuf,
    private val gpu: GpuRows?,
) : UpdateWriter(buffer) {
    override fun synchronize() {
        gpu?.finish()
    }

    private var start = writerIndex
    private var count = 0
    private var scratch = buffers.get()
    private var fields = scratch.fields

    override fun append(
        count: Int,
        value: Int,
    ) {
        if (this.count == 0) {
            if (scratch.busy) {
                scratch = Scratch()
                fields = scratch.fields
            }
            scratch.busy = true
        }
        val offset = this.count++ * 8
        if (offset == fields.capacity()) {
            val replacement = direct(offset * 2)
            replacement.put(fields.clear())
            fields = replacement
        }
        fields.putInt(offset, value)
        fields.putInt(offset + 4, writerIndex + count - start)
    }

    override fun commit() {
        val bytes = (writerIndex - start) ushr 3
        if (bytes == 0) return
        val offset = start ushr 3
        scratch.busy = false
        if (bytes <= 4) {
            // Short skip runs need fewer operations than a JNI transition or a GPU row.
            var word = 0
            for (i in 0 until count) {
                word = word or (fields.getInt(i * 8) shl (32 - fields.getInt(i * 8 + 4)))
            }
            for (i in 0 until bytes) {
                buffer.setByte(offset + i, word ushr (24 - i * 8))
            }
        } else if (gpu != null) {
            gpu.queue(buffer, offset, fields, count, bytes)
        } else {
            val result = if (bytes <= scratch.result.capacity()) scratch.result else direct(bytes)
            NativeUpdates.pack(fields, count, result, bytes)
            buffer.setBytes(offset, result.clear().limit(bytes))
        }
        start = writerIndex
        count = 0
    }

    private companion object {
        private val buffers = ThreadLocal.withInitial { Scratch() }
    }
}

/** One command for all player passes and NPC worlds. Split oversized ticks at row boundaries. */
private class GpuRows {
    private val input by lazy { direct(16 * 1024 * 1024) }
    private val output by lazy { direct(8 * 1024 * 1024) }
    private val buffers = arrayOfNulls<ByteBuf>(MAX_ROWS)
    private val offsets = IntArray(MAX_ROWS)
    private var rows = 0
    private var fieldsEnd = MAX_ROWS * 16
    private var outputEnd = 0

    @Synchronized
    fun queue(
        buffer: ByteBuf,
        offset: Int,
        fields: ByteBuffer,
        count: Int,
        bytes: Int,
    ) {
        if (rows == MAX_ROWS || fieldsEnd + count * 8 > input.capacity() || outputEnd + bytes > output.capacity()) {
            finish()
        }
        val header = rows * 16
        input.putInt(header, fieldsEnd / 4)
        input.putInt(header + 4, count)
        input.putInt(header + 8, outputEnd / 4)
        input.putInt(header + 12, bytes)
        input.position(fieldsEnd)
        input.put(fields.clear().limit(count * 8))
        fields.clear()
        fieldsEnd += count * 8
        outputEnd += (bytes + 3) and -4
        offsets[rows] = offset
        buffers[rows++] = buffer
    }

    @Synchronized
    fun finish() {
        if (rows == 0) return
        try {
            synchronized(NativeUpdates) { NativeUpdates.submit(input, rows, output) }
            for (i in 0 until rows) {
                val start = input.getInt(i * 16 + 8) * 4
                val length = input.getInt(i * 16 + 12)
                output.clear().position(start).limit(start + length)
                checkNotNull(buffers[i]).setBytes(offsets[i], output)
            }
        } finally {
            clear()
        }
    }

    fun clear() {
        buffers.fill(null, 0, rows)
        rows = 0
        fieldsEnd = MAX_ROWS * 16
        outputEnd = 0
    }

    private companion object {
        private const val MAX_ROWS = 16384
    }
}
