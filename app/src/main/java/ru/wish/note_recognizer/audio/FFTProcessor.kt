package ru.wish.note_recognizer.audio

import android.util.Log
import org.jtransforms.fft.DoubleFFT_1D
//import kotlin.math.abs
//import kotlin.math.pow
import kotlin.math.sqrt

data class FFTResult(
    val magnitudes: DoubleArray,  // амплитуды
    val frequencies: DoubleArray, // соответствующие частоты
    val sampleRate: Int // частота дискретизации
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as FFTResult

        if (!magnitudes.contentEquals(other.magnitudes)) return false
        if (!frequencies.contentEquals(other.frequencies)) return false
        if (sampleRate != other.sampleRate) return false

        return true
    }

    override fun hashCode(): Int {
        var result = magnitudes.contentHashCode()
        result = 31 * result + frequencies.contentHashCode()
        result = 31 * result + sampleRate
        return result
    }
}

object FFTProcessor {
    private const val TAG = "FFTProcessor"

//    fun processAudio(samples: DoubleArray, sampleRate: Int): FFTResult? {
//        try {
//            if (samples.isEmpty() || sampleRate <= 0) {
//                Log.e(TAG, "Invalid input: empty samples or invalid sample rate")
//                return null
//            }
//
//            // Pad samples to next power of 2 for FFT efficiency
//            val fftSize = nextPowerOfTwo(samples.size)
//            if (fftSize == 0) {
//                Log.e(TAG, "FFT size calculation resulted in zero")
//                return null
//            }
//            val paddedSamples = DoubleArray(fftSize)
//
//            // Copy samples and pad with zeros
//            samples.copyInto(paddedSamples, 0, 0, samples.size.coerceAtMost(fftSize))
//
//            // Apply Hanning window
//            applyHanningWindow(paddedSamples)
//
//            // Perform FFT
//            val fft = DoubleFFT_1D(fftSize.toLong())
//            fft.realForwardFull(paddedSamples)
//
//            // Extract magnitude spectrum (first half due to conjugate symmetry)
//            val halfSize = fftSize / 2
//            val magnitudes = DoubleArray(halfSize)
//            val frequencies = DoubleArray(halfSize)
//
//            for (i in 0 until halfSize) {
//                val real = paddedSamples[2 * i]
//                val imag = paddedSamples[2 * i + 1]
//                magnitudes[i] = sqrt(real * real + imag * imag)
//                frequencies[i] = i.toDouble() * sampleRate / fftSize
//            }
//
//            return FFTResult(magnitudes, frequencies, sampleRate)
//        } catch (e: Exception) {
//            Log.e(TAG, "Error processing FFT", e)
//            return null
//        }
//    }
    fun processAudio(samples: DoubleArray, sampleRate: Int): FFTResult? {
        try {
            if (samples.isEmpty() || sampleRate <= 0) {
                Log.e(TAG, "Invalid input: empty samples or invalid sample rate")
                return null
            }

            // Pad samples to next power of 2 for FFT efficiency
            val fftSize = nextPowerOfTwo(samples.size)
            if (fftSize == 0) {
                Log.e(TAG, "FFT size calculation resulted in zero")
                return null
            }

            // For realForwardFull, we need array of length 2 * fftSize
            val fftInput = DoubleArray(2 * fftSize)

            // Copy samples to real parts (even indices), imaginary parts remain 0
            for (i in samples.indices) {
                if (i < fftSize) {
                    fftInput[2 * i] = samples[i]
                }
            }

            // Apply Hanning window to real parts only
            for (i in 0 until fftSize) {
                val multiplier = 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * i / (fftSize - 1)))
                fftInput[2 * i] *= multiplier
            }

            // Perform FFT
            val fft = DoubleFFT_1D(fftSize.toLong())
            fft.realForwardFull(fftInput)

            // Extract magnitude spectrum (first half due to conjugate symmetry)
            val halfSize = fftSize / 2
            val magnitudes = DoubleArray(halfSize)
            val frequencies = DoubleArray(halfSize)

            for (i in 0 until halfSize) {
                val real = fftInput[2 * i]
                val imag = fftInput[2 * i + 1]
                magnitudes[i] = sqrt(real * real + imag * imag)
                frequencies[i] = i.toDouble() * sampleRate / fftSize
            }

            return FFTResult(magnitudes, frequencies, sampleRate)
        } catch (e: Exception) {
            Log.e(TAG, "Error processing FFT", e)
            return null
        }
    }

    fun processAudioWindow(audioData: WavData, windowSizeMs: Double = 23.2, hopSizeMs: Double = 11.6): List<FFTResult> {
        try {
            val sampleRate = audioData.sampleRate
            val samples = audioData.samples

            // Convert window size to samples
            val windowSize = (windowSizeMs * sampleRate / 1000).toInt()
            val hopSize = (hopSizeMs * sampleRate / 1000).toInt()

            val results = mutableListOf<FFTResult>()

            var startSample = 0
            while (startSample + windowSize < samples.size) {
                val windowSamples = samples.sliceArray(startSample until startSample + windowSize)
                val fftResult = processAudio(windowSamples, sampleRate)
                if (fftResult != null) {
                    results.add(fftResult)
                }
                startSample += hopSize
            }

            // If there's remaining audio, process the last window
            if (startSample < samples.size && results.isEmpty()) {
                val lastWindowSize = samples.size - startSample
                if (lastWindowSize >= windowSize / 4) { // Minimum window size
                    val windowSamples = samples.sliceArray(startSample until samples.size)
                    val fftResult = processAudio(windowSamples, sampleRate)
                    if (fftResult != null) {
                        results.add(fftResult)
                    }
                }
            }

            return results
        } catch (e: Exception) {
            Log.e(TAG, "Error processing audio window", e)
            return emptyList()
        }
    }

    private fun nextPowerOfTwo(value: Int): Int {
        var v = value
        v--
        v = v or (v shr 1)
        v = v or (v shr 2)
        v = v or (v shr 4)
        v = v or (v shr 8)
        v = v or (v shr 16)
        v++
        return v
    }

//    private fun applyHanningWindow(samples: DoubleArray) {
//        val size = samples.size
//        for (i in samples.indices) {
//            val multiplier = 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * i / (size - 1)))
//            samples[i] *= multiplier
//        }
//    }
}
