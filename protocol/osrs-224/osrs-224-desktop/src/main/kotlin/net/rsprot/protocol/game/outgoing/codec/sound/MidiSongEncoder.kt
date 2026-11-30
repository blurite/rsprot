package net.rsprot.protocol.game.outgoing.codec.sound

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.sound.MidiSong
import net.rsprot.protocol.message.codec.MessageEncoder

public class MidiSongEncoder : MessageEncoder<MidiSong> {
    override val prot: ServerProt = GameServerProt.MIDI_SONG

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: MidiSong,
    ) {
        buffer.p2Alt3(message.id)
    }
}
