package ru.wish.note_recognizer.audio

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavData(
    val sampleRate: Int,
    val channels: Int,
    val samples: DoubleArray,
    val sampleSize: Int // in bits
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as WavData

        if (sampleRate != other.sampleRate) return false
        if (channels != other.channels) return false
        if (!samples.contentEquals(other.samples)) return false
        if (sampleSize != other.sampleSize) return false

        return true
    }

    override fun hashCode(): Int {
        var result = sampleRate
        result = 31 * result + channels
        result = 31 * result + samples.contentHashCode()
        result = 31 * result + sampleSize
        return result
    }
}

object WavReader {
    private const val TAG = "WavReader"

    fun readWavFile(file: File): WavData? {
        try {
            FileInputStream(file).use { inputStream ->
                val header = ByteArray(44)
                val read = inputStream.read(header)
                if (read != 44) {
                    Log.e(TAG, "Invalid WAV header")
                    return null
                }

                val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)

//                println("------------------------------")
//                println(buffer.remaining())
//                println("------------------------------")

                // Check RIFF header
                val riff = String(header, 0, 4)
                if (riff != "RIFF") {
                    Log.e(TAG, "Not a RIFF file")
                    return null
                }

                // Skip file size (4 bytes)
                buffer.position(8)

                // Check WAVE format
                val wave = String(header, 8, 4)
                if (wave != "WAVE") {
                    Log.e(TAG, "Not a WAVE file")
                    return null
                }

                // Check fmt chunk
                val fmt = String(header, 12, 4)
                if (fmt != "fmt ") {
                    Log.e(TAG, "No fmt chunk found")
                    return null
                }

                // Format section starts at byte 16, size 20 for PCM
                buffer.position(16)
                val fmtSize = buffer.int
                if (fmtSize != 16 && fmtSize != 18 && fmtSize != 40) {
                    Log.e(TAG, "Unsupported fmt chunk size: $fmtSize")
                    return null
                }

                val audioFormat = buffer.short
                if (audioFormat != 1.toShort()) {
                    Log.e(TAG, "Unsupported audio format: $audioFormat")
                    return null
                }

                val channels = buffer.short.toInt()
                val sampleRate = buffer.int
                // Skip byte rate (4 bytes) and block align (2 bytes)
                buffer.position(34)  // Move to bits per sample position
                val sampleSize = buffer.short.toInt() // bits per sample

                // Validate basic parameters
                if (channels <= 0) {
                    Log.e(TAG, "Invalid number of channels: $channels")
                    return null
                }
                if (sampleSize <= 0 || sampleSize % 8 != 0) {
                    Log.e(TAG, "Invalid sample size: $sampleSize bits")
                    return null
                }
                if (sampleRate <= 0) {
                    Log.e(TAG, "Invalid sample rate: $sampleRate")
                    return null
                }

                // Calculate data chunk position based on fmt chunk size
                // RIFF header: 8 bytes (RIFF + size) + 4 bytes (WAVE) = 12 bytes
                // fmt chunk: 4 bytes (ID) + 4 bytes (size) + fmtSize = 8 + fmtSize
                val dataOffset = 12 + 8 + fmtSize
                var dataSize = 0

                // Check if data chunk is within the header buffer we already read
                if (dataOffset + 8 <= header.size) {
                    // Data chunk header is in buffer, read it directly
                    val dataChunkId = String(header, dataOffset, 4)
                    if (dataChunkId != "data") {
                        Log.e(TAG, "Expected data chunk, found: $dataChunkId at offset $dataOffset")
                        return null
                    }
                    buffer.position(dataOffset + 4)
                    dataSize = buffer.int
                } else {
                    // Data chunk starts after header buffer, need to skip
                    val skipAmount = (dataOffset + 4) - header.size // Skip to data size
                    inputStream.skip(skipAmount.toLong())
                    val dataSizeBuffer = ByteArray(4)
                    inputStream.read(dataSizeBuffer)
                    dataSize = ByteBuffer.wrap(dataSizeBuffer).order(ByteOrder.LITTLE_ENDIAN).int
                }


                // Read samples
                val bytesPerSample = sampleSize / 8
                val numSamples = dataSize / bytesPerSample / channels
                val samples = DoubleArray(numSamples)

                for (i in 0 until numSamples) {
                    var sampleValue = 0.0

                    for (ch in 0 until channels) {
                        val sampleBytes = ByteArray(bytesPerSample)
                        inputStream.read(sampleBytes)
                        val buffer = ByteBuffer.wrap(sampleBytes).order(ByteOrder.LITTLE_ENDIAN)

                        val rawValue = when (bytesPerSample) {
                            1 -> buffer.get().toInt() // 8-bit
                            2 -> buffer.short.toInt() // 16-bit
                            3 -> { // 24-bit
                                val bytes24 = ByteArray(4)
                                System.arraycopy(sampleBytes, 0, bytes24, 1, 3)
                                ByteBuffer.wrap(bytes24).order(ByteOrder.LITTLE_ENDIAN).int shr 8
                            }
                            4 -> buffer.int // 32-bit
                            else -> 0
                        }

                        // Normalize to -1.0 to 1.0 range
                        val normalized = rawValue.toDouble() / (1 shl (sampleSize - 1)).toDouble()
                        sampleValue += normalized
                    }

                    // Average channels for mono output
                    samples[i] = sampleValue / channels
                }

                return WavData(sampleRate, channels, samples, sampleSize)
            }
        } catch (e: IOException) {
            Log.e(TAG, "Error reading WAV file", e)
            return null
        }
    }
}
