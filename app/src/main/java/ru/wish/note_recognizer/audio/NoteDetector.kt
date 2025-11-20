package ru.wish.note_recognizer.audio

import android.util.Log
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt

data class Note(
    val name: String,
    val octave: Int,
    val frequency: Double,
    val confidence: Double
) {
    val noteWithOctave: String = "$name$octave"
}

object NoteDetector {
    private const val TAG = "NoteDetector"
    private const val A4_FREQUENCY = 440.0 // Standard A4 tuning frequency

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun detectNotes(fftResult: FFTResult, minConfidence: Double = 0.1): List<Note> {
        try {
            val magnitudes = fftResult.magnitudes
            val frequencies = fftResult.frequencies

            // Check if we have valid magnitude data
            val maxMagnitude = findMaximumMagnitude(magnitudes)
            if (maxMagnitude <= 0.0) {
                Log.w(TAG, "No valid magnitude data in FFT result")
                return emptyList()
            }

            // Find peaks in the spectrum
            val peaks = findPeaks(magnitudes, frequencies)

            // Convert peaks to notes
            val notes = mutableListOf<Note>()

            for (peak in peaks) {
                val note = frequencyToNote(peak.frequency)
                val confidence = peak.magnitude / maxMagnitude

                if (confidence >= minConfidence && note != null) {
                    notes.add(note.copy(confidence = confidence))
                }
            }

            // Sort by confidence descending
            return notes.sortedByDescending { it.confidence }
        } catch (e: Exception) {
            Log.e(TAG, "Error detecting notes", e)
            return emptyList()
        }
    }

    private fun findPeaks(magnitudes: DoubleArray, frequencies: DoubleArray): List<Peak> {
        val peaks = mutableListOf<Peak>()
        val minPeakDistance = 10 // minimum bin distance between peaks
        val threshold = findThreshold(magnitudes)

        for (i in 1 until magnitudes.size - 1) {
            if (magnitudes[i] > threshold &&
                magnitudes[i] > magnitudes[i - 1] &&
                magnitudes[i] > magnitudes[i + 1]) {

                // Check minimum distance from other peaks
                val tooClose = peaks.any { abs(it.binIndex - i) < minPeakDistance }
                if (!tooClose) {
                    peaks.add(Peak(magnitudes[i], frequencies[i], i))
                }
            }
        }

        // Also include DC component if significant
        if (magnitudes[0] > threshold * 2) {
            peaks.add(Peak(magnitudes[0], frequencies[0], 0))
        }

        return peaks
    }

    private fun findThreshold(magnitudes: DoubleArray): Double {
        // Use mean + k * std_dev as threshold
        val mean = magnitudes.average()
        val variance = magnitudes.map { (it - mean) * (it - mean) }.average()
        val stdDev = kotlin.math.sqrt(variance)
        return mean + 2.5 * stdDev
    }

    private fun findMaximumMagnitude(magnitudes: DoubleArray): Double {
        return magnitudes.maxOrNull() ?: 0.0
    }

    private fun frequencyToNote(frequency: Double): Note? {
        if (frequency <= 0.0) return null

        // Calculate note number relative to A4
        val noteNumber = 69 + 12 * log2(frequency / A4_FREQUENCY)

        // Round to nearest semitone
        val roundedNoteNumber = noteNumber.roundToInt()

        // MIDI note 0 is C-1, so we need to handle negative octaves
        val midiNote = roundedNoteNumber
        val octave = (midiNote / 12) - 1
        val noteIndex = midiNote % 12

        if (noteIndex < 0 || noteIndex >= NOTE_NAMES.size) {
            Log.w(TAG, "Invalid note index: $noteIndex for freq: $frequency")
            return null
        }

        val noteName = NOTE_NAMES[noteIndex]

        // Calculate actual frequency of the note
        val noteFrequency = A4_FREQUENCY * Math.pow(2.0, (midiNote - 69) / 12.0)

        return Note(noteName, octave, noteFrequency, 0.0) // Confidence will be set later
    }

    /**
     * Analyzes multiple FFT windows and determines the most consistent notes
     * Returns notes detected across time windows, merging similar notes
     */
    fun detectNotesFromTimeSeries(fftResults: List<FFTResult>, minConfidence: Double = 0.1): List<Note> {
        if (fftResults.isEmpty()) return emptyList()

        val allNotes = mutableMapOf<String, MutableList<Note>>()

        for (fftResult in fftResults) {
            val frameNotes = detectNotes(fftResult, 0.0) // Use 0.0 to get all potential notes

            for (note in frameNotes) {
                allNotes.computeIfAbsent(note.noteWithOctave) { mutableListOf() }.add(note)
            }
        }

        // Merge notes of the same type across frames
        val mergedNotes = mutableListOf<Note>()

        for ((noteKey, notes) in allNotes) {
            if (notes.size < 2) continue // Require at least 2 frames to confirm

            // Average frequency and calculate maximum confidence
            val avgFrequency = notes.map { it.frequency }.average()
            val maxConfidence = notes.map { it.confidence }.maxOrNull() ?: 0.0
            val avgConfidence = notes.map { it.confidence }.average()

            // Use the first note as template but update with average values
            val firstNote = notes[0]
            mergedNotes.add(Note(
                firstNote.name,
                firstNote.octave,
                avgFrequency,
                maxConfidence // Use max confidence as the representative confidence
            ))
        }

        // Sort by confidence and return
        return mergedNotes.sortedByDescending { it.confidence }
            .take(5) // Limit to top 5 notes to avoid overwhelming
    }

    private data class Peak(
        val magnitude: Double,
        val frequency: Double,
        val binIndex: Int
    )
}
