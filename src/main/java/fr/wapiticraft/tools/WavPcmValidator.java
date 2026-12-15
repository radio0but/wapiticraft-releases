package fr.wapiticraft.tools;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Strict validator for RIFF/WAVE files containing integer PCM samples. */
final class WavPcmValidator {
    private WavPcmValidator() {}

    static void validate(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            long fileLength = file.length();
            if (fileLength < 44) throw new IOException("WAV header is incomplete");
            if (!readFourCc(file).equals("RIFF")) throw new IOException("Missing RIFF signature");
            long riffLength = readUnsignedInt(file);
            if (riffLength + 8 != fileLength) throw new IOException("RIFF length does not match file length");
            if (!readFourCc(file).equals("WAVE")) throw new IOException("Missing WAVE signature");

            boolean foundFormat = false;
            boolean foundData = false;
            int channelCount = 0;
            long sampleRate = 0;
            long byteRate = 0;
            int blockAlign = 0;
            int bitsPerSample = 0;
            long dataLength = 0;
            long position = 12;
            int chunkCount = 0;
            while (position + 8 <= fileLength) {
                if (++chunkCount > 4_096) throw new IOException("Too many WAV chunks");
                file.seek(position);
                String id = readFourCc(file);
                long chunkLength = readUnsignedInt(file);
                long payloadStart = position + 8;
                if (chunkLength > fileLength - payloadStart) throw new IOException("WAV chunk exceeds file length");
                if (id.equals("fmt ")) {
                    if (foundFormat || chunkLength < 16) throw new IOException("Invalid PCM format chunk");
                    foundFormat = true;
                    int encoding = readUnsignedShort(file);
                    channelCount = readUnsignedShort(file);
                    sampleRate = readUnsignedInt(file);
                    byteRate = readUnsignedInt(file);
                    blockAlign = readUnsignedShort(file);
                    bitsPerSample = readUnsignedShort(file);
                    if (encoding != 1) throw new IOException("Only integer PCM WAV is supported");
                } else if (id.equals("data")) {
                    if (foundData) throw new IOException("Multiple WAV data chunks are not supported");
                    foundData = true;
                    dataLength = chunkLength;
                }
                long paddedLength = chunkLength + (chunkLength & 1L);
                if (paddedLength > fileLength - payloadStart) throw new IOException("Missing WAV chunk padding");
                position = payloadStart + paddedLength;
            }
            if (position != fileLength) throw new IOException("Trailing bytes after WAV chunks");
            if (!foundFormat || !foundData || dataLength == 0) throw new IOException("WAV needs PCM format and sample data");
            if (channelCount < 1 || channelCount > 8 || sampleRate < 8_000 || sampleRate > 192_000)
                throw new IOException("Unsupported PCM channel count or sample rate");
            if (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32)
                throw new IOException("Unsupported PCM sample width");
            int expectedAlign = channelCount * bitsPerSample / 8;
            if (blockAlign != expectedAlign || byteRate != sampleRate * expectedAlign || dataLength % expectedAlign != 0)
                throw new IOException("Inconsistent PCM frame sizes");
        }
    }

    private static String readFourCc(RandomAccessFile file) throws IOException {
        byte[] bytes = new byte[4];
        file.readFully(bytes);
        return new String(bytes, StandardCharsets.US_ASCII);
    }

    private static int readUnsignedShort(RandomAccessFile file) throws IOException {
        int low = file.readUnsignedByte();
        return low | file.readUnsignedByte() << 8;
    }

    private static long readUnsignedInt(RandomAccessFile file) throws IOException {
        long low = file.readUnsignedByte();
        return low | (long) file.readUnsignedByte() << 8 | (long) file.readUnsignedByte() << 16
            | (long) file.readUnsignedByte() << 24;
    }
}
