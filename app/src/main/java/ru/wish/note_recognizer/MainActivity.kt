package ru.wish.note_recognizer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import ru.wish.note_recognizer.audio.Note
import ru.wish.note_recognizer.audio.FFTProcessor
import ru.wish.note_recognizer.audio.NoteDetector
import ru.wish.note_recognizer.audio.WavReader
import ru.wish.note_recognizer.ui.theme.NoterecognizerTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NoterecognizerTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    NoteRecognizerApp(
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteRecognizerApp(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var processingStatus by remember { mutableStateOf("") }
    var detectedNotes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var selectedFile by remember { mutableStateOf<File?>(null) }

    // File picker launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                scope.launch {
                    processWavFile(context, uri, onStatusUpdate = { status ->
                        processingStatus = status
                    }, onNotesDetected = { notes ->
                        detectedNotes = notes
                        selectedFile = File(uri.path ?: "")
                    })
                }
            }
        }
    }

    // Permission launcher for Android 13+
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            openFilePicker(filePickerLauncher)
        } else {
            processingStatus = "Permission denied"
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Text(
            text = "Note Recognizer",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(16.dp)
        )

        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.READ_MEDIA_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        openFilePicker(filePickerLauncher)
                    } else {
                        permissionLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO)
                    }
                } else {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        openFilePicker(filePickerLauncher)
                    } else {
                        permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }
            },
            modifier = Modifier.padding(16.dp)
        ) {
            Text("Select WAV File")
        }

        if (processingStatus.isNotEmpty()) {
            Text(
                text = processingStatus,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp)
            )
        }

        if (detectedNotes.isNotEmpty()) {
            Text(
                text = "Detected Notes:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(detectedNotes) { note ->
                    NoteCard(note)
                }
            }
        }
    }
}

private fun openFilePicker(filePickerLauncher: androidx.activity.result.ActivityResultLauncher<Intent>) {
    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        type = "audio/*"
        addCategory(Intent.CATEGORY_OPENABLE)
    }
    filePickerLauncher.launch(intent)
}

@Composable
fun NoteCard(note: Note) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = note.noteWithOctave,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format("%.2f Hz", note.frequency),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
            }
            Text(
                text = String.format("%.1f%%", note.confidence * 100),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.Green
            )
        }
    }
}

private suspend fun processWavFile(
    context: android.content.Context,
    uri: Uri,
    onStatusUpdate: (String) -> Unit,
    onNotesDetected: (List<Note>) -> Unit
) {
    try {
        onStatusUpdate("Reading WAV file...")

        // Convert URI to File if possible, or read directly
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw Exception("Cannot open file")

        val tempFile = File(context.cacheDir, "temp_audio.wav")
        tempFile.outputStream().use { output ->
            inputStream.use { input ->
                input.copyTo(output)
            }
        }

        val wavData = WavReader.readWavFile(tempFile)
        if (wavData == null) {
            onStatusUpdate("Invalid WAV file format")
            return
        }

        println("------------------------")
        println(wavData.toString())
        println("------------------------")

        onStatusUpdate("Processing audio (FFT)...")

        // Process entire file with sliding windows
        val fftResults = FFTProcessor.processAudioWindow(wavData, 23.2, 11.6)

        if (fftResults.isEmpty()) {
            onStatusUpdate("No FFT results")
            return
        }

        onStatusUpdate("Detecting notes...")

        // Detect notes across all time windows
        val notes = NoteDetector.detectNotesFromTimeSeries(fftResults, 0.05)

        onStatusUpdate("Ready")
        onNotesDetected(notes)

        // Clean up
        tempFile.delete()

    } catch (e: Exception) {
        Log.e("NoteRecognizerApp", "Error processing file", e)
        onStatusUpdate("Error: ${e.message}")
    }
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    NoterecognizerTheme {
        NoteRecognizerApp()
    }
}
