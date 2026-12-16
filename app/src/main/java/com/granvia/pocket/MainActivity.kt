package com.granvia.pocket

import android.Manifest
import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFFE7F0EA)
private val Green = Color(0xFF9AD8B5)
private val Dim = Color(0xFF91A49A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        DebugLog.record(this, "MainActivity.onCreate entered")
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(7, 17, 15)
        window.navigationBarColor = android.graphics.Color.rgb(7, 17, 15)
        DebugLog.record(this, "MainActivity setting Compose content")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color(0xFF07110F),
                surface = Color(0xFF101C18),
                primary = Green,
                onPrimary = Color(0xFF07110F),
                onBackground = Ink,
                onSurface = Ink
            )) { PocketScreen() }
        }
        DebugLog.record(this, "MainActivity.setContent completed")
    }
}

data class UiState(
    val output: String = "",
    val status: String = "Choose your local Gemma model in Settings.",
    val modelPath: String? = null,
    val modelName: String = "No model selected",
    val backend: String = "Not loaded",
    val busy: Boolean = false,
    val ready: Boolean = false,
    val clickSound: Boolean = true
)

private class GemmaRuntime(context: Application) {
    private val cache = File(context.cacheDir, "litert-cache").apply { mkdirs() }.absolutePath
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    suspend fun load(path: String): String = withContext(Dispatchers.IO) {
        close()
        var gpuError = "GPU initialisation failed"
        val gpu = Engine(EngineConfig(modelPath = path, backend = Backend.GPU(), cacheDir = cache))
        try {
            gpu.initialize()
            engine = gpu
            conversation = gpu.createConversation(ConversationConfig(systemInstruction = Contents.of(SYSTEM_PROMPT)))
            return@withContext "GPU"
        } catch (error: Throwable) {
            gpuError = error.message ?: gpuError
            if (gpu.isInitialized()) runCatching { gpu.close() }
        }

        val cpu = Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), cacheDir = cache))
        try {
            cpu.initialize()
            engine = cpu
            conversation = cpu.createConversation(ConversationConfig(systemInstruction = Contents.of(SYSTEM_PROMPT)))
            "CPU"
        } catch (error: Throwable) {
            if (cpu.isInitialized()) runCatching { cpu.close() }
            throw IllegalStateException("GPU failed: " + gpuError + ". CPU failed: " + (error.message ?: "initialisation error"), error)
        }
    }

    suspend fun answer(prompt: String): String = withContext(Dispatchers.IO) {
        val active = conversation ?: error("Choose and load a local .litertlm model first.")
        val result = StringBuilder()
        active.sendMessageAsync(prompt, maxOutputToken = 384).collect { result.append(it.toString()) }
        result.toString().trim()
    }

    fun close() {
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }

    companion object {
        private const val SYSTEM_PROMPT = """
You are Pocket, a concise and accurate private language assistant running entirely on this device.
Translation requests always take priority over conversational replies. Follow the user's explicit translate instruction and target language. If no target is stated, translate Spanish into English, Central Catalan into English, and English phrases or sentences into Spanish from Spain. If Catalan is requested, use natural Central Catalan from Barcelona. Never reply with agreement, a description of Pocket, or a conversational response to a translation request. Return ONLY the translated text unless the user explicitly asks for an explanation.
For general questions, answer directly and accurately. Do not invent facts; say when uncertain.
Unit conversions are performed by Pocket's exact local conversion functions.
"""
    }
}

private val translationIntent = Regex("""(?i)\\b(translate|translation|how do you say|what does)\\b""")
private const val TRANSLATION_REQUEST_PREFIX = """
TASK: TRANSLATION ONLY.
The user is asking you to translate, not to chat or answer conversationally.
Read the user's message as an instruction. Identify the exact text they want translated and the requested target language.
If a target language is explicitly named, use it. Use Spanish as spoken in Spain for Spanish.
If no target is stated: translate Spanish into natural English; translate Central Catalan from Barcelona into natural English; translate English phrases or sentences into natural Spanish from Spain.
If the user asks for Catalan, use natural Central Catalan from Barcelona.
Return ONLY the translation. Do not agree, explain, discuss Pocket, repeat these instructions, or add quotation marks.
USER REQUEST:
"""

private object AbilityRouter {
    private val kmMi = Regex("""(?i)^\s*(-?\d+(?:[.,]\d+)?)\s*(km|kilometers?|kilometres?)\s*(?:to|in|into)\s*(miles?|mi)\s*[?.!]*\s*$""")
    private val miKm = Regex("""(?i)^\s*(-?\d+(?:[.,]\d+)?)\s*(miles?|mi)\s*(?:to|in|into)\s*(km|kilometers?|kilometres?)\s*[?.!]*\s*$""")
    private val stKg = Regex("""(?i)^\s*(-?\d+(?:[.,]\d+)?)\s*(st|stones?)\s*(?:to|in|into)\s*(kg|kilos?|kilograms?)\s*[?.!]*\s*$""")
    private val kgSt = Regex("""(?i)^\s*(-?\d+(?:[.,]\d+)?)\s*(kg|kilos?|kilograms?)\s*(?:to|in|into)\s*(st|stones?)\s*[?.!]*\s*$""")

    fun resolve(text: String): String? {
        value(kmMi, text)?.let { return fmt(it) + " km = " + fmt(it * 0.621371192) + " miles" }
        value(miKm, text)?.let { return fmt(it) + " miles = " + fmt(it / 0.621371192) + " km" }
        value(stKg, text)?.let { return fmt(it) + " st = " + fmt(it * 6.35029318) + " kg" }
        value(kgSt, text)?.let { return fmt(it) + " kg = " + fmt(it / 6.35029318) + " st" }
        return null
    }

    private fun value(regex: Regex, text: String): Double? =
        regex.matchEntire(text)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    private fun fmt(value: Double) = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}

class PocketViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pocket", 0)
    private val runtime = GemmaRuntime(app)
    private val tone = ToneGenerator(AudioManager.STREAM_SYSTEM, 9)
    private val _state = mutableStateOf(
        UiState(
            modelPath = prefs.getString("model_path", null),
            modelName = prefs.getString("model_name", "No model selected") ?: "No model selected",
            clickSound = prefs.getBoolean("click_sound", true)
        )
    )
    val state: androidx.compose.runtime.State<UiState> = _state

    init {
        val path = _state.value.modelPath
        if (!path.isNullOrBlank() && File(path).exists()) {
            _state.value = _state.value.copy(status = "Model file found. Load it when ready.")
        } else if (!path.isNullOrBlank()) {
            _state.value = _state.value.copy(modelPath = null, modelName = "No model selected", status = "Saved model file not found.")
        }
    }

    fun importModel(uri: Uri, resolver: ContentResolver) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, status = "Copying model into Pocket…")
            try {
                val file = withContext(Dispatchers.IO) {
                    var cursor: Cursor? = null
                    val name = try {
                        cursor = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        if (cursor != null && cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                        else "selected-model.litertlm"
                    } finally { cursor?.close() }
                    require(name.endsWith(".litertlm", true)) { "Select the Gemma .litertlm model file." }
                    val dir = File(getApplication<Application>().filesDir, "models").apply { mkdirs() }
                    val target = File(dir, name.substringAfterLast('/').substringAfterLast('\\'))
                    val temp = File(dir, target.name + ".part")
                    resolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(temp).use { output -> input.copyTo(output, 1024 * 1024) }
                    } ?: error("Android could not read the selected file.")
                    if (target.exists()) target.delete()
                    check(temp.renameTo(target)) { "Could not finish copying the model." }
                    target
                }
                prefs.edit().putString("model_path", file.absolutePath).putString("model_name", file.name).apply()
                _state.value = _state.value.copy(modelPath = file.absolutePath, modelName = file.name, busy = false)
                loadModel()
            } catch (error: Throwable) {
                _state.value = _state.value.copy(busy = false, status = error.message ?: "Model import failed.")
            }
        }
    }

    fun loadModel() {
        val path = _state.value.modelPath ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, status = "Loading Gemma locally…")
            try {
                val backend = runtime.load(path)
                _state.value = _state.value.copy(busy = false, ready = true, backend = backend, status = "Gemma ready · " + backend)
            } catch (error: Throwable) {
                _state.value = _state.value.copy(busy = false, ready = false, backend = "Not loaded", status = error.message ?: "Model load failed.")
            }
        }
    }

    fun submit(input: String) {
        val request = input.trim()
        if (request.isEmpty() || _state.value.busy) return
        val conversion = AbilityRouter.resolve(request)
        viewModelScope.launch {
            _state.value = _state.value.copy(output = "", busy = true, status = if (conversion != null) "CONVERSION" else "THINKING · ON DEVICE")
            try {
                val answer = conversion ?: run {
                    check(_state.value.ready) { "Open Settings and choose your Gemma .litertlm model first." }
                    runtime.answer(if (translationIntent.containsMatchIn(request)) TRANSLATION_REQUEST_PREFIX + request else request)
                }
                check(answer.isNotBlank()) { "Gemma returned an empty response." }
                val shown = StringBuilder()
                answer.forEach { ch ->
                    shown.append(ch)
                    _state.value = _state.value.copy(output = shown.toString())
                    if (ch.isWhitespace() && _state.value.clickSound) runCatching { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 28) }
                    delay(18)
                }
                _state.value = _state.value.copy(busy = false, status = "Ready · " + _state.value.backend)
            } catch (error: Throwable) {
                _state.value = _state.value.copy(busy = false, status = "REQUEST FAILED", output = error.message ?: "Request failed.")
            }
        }
    }

    fun setClickSound(value: Boolean) {
        prefs.edit().putBoolean("click_sound", value).apply()
        _state.value = _state.value.copy(clickSound = value)
    }

    override fun onCleared() {
        runtime.close()
        tone.release()
        super.onCleared()
    }
}

@Composable
private fun PocketScreen(vm: PocketViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state
    var prompt by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri, context.contentResolver)
    }
    val debugLogExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                val logFile = DebugLog.file(context)
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    logFile.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Android could not write the debug log.")
                DebugLog.record(context, "Debug log exported by user")
            }.onFailure { DebugLog.record(context, "Debug log export failed", it) }
        }
    }
    val speechIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your request")
        }
    }
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!words.isNullOrBlank()) prompt = words
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) speechLauncher.launch(speechIntent)
    }

    val transition = rememberInfiniteTransition(label = "pocket-background")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(22000), RepeatMode.Reverse), label = "phase")
    val background = Brush.linearGradient(
        listOf(Color(0xFF06110E), Color(0xFF10251F), Color(0xFF101A29), Color(0xFF050C0B)),
        start = Offset(0f, phase * 1500f),
        end = Offset(1100f, 1500f - phase * 900f)
    )

    Box(Modifier.fillMaxSize().background(background).imePadding().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("POCKET", color = Ink, fontFamily = FontFamily.Monospace, fontSize = 21.sp)
                    Text("PERSONAL TERMINAL", color = Green, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                TextButton(onClick = { settings = true }) {
                    Text("SETTINGS  +", color = Green, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(state.status.uppercase(), color = if (state.busy) Green else Dim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.Bottom) {
                if (state.output.isBlank()) {
                    Text(
                        "READY.\n\nType or speak a request.\n\nSpanish ↔ English\nCatalan ↔ English\nKilometres ↔ miles\nStones ↔ kilograms",
                        color = Dim, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 25.sp
                    )
                } else {
                    Text(state.output, color = Ink, fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 24.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().background(Color(0xCC0A1713), RoundedCornerShape(7.dp)).padding(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.weight(1f).padding(8.dp),
                    textStyle = TextStyle(color = Ink, fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { vm.submit(prompt); prompt = "" }),
                    maxLines = 4,
                    decorationBox = { inner ->
                        Box {
                            if (prompt.isEmpty()) Text("Enter request…", color = Dim, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                            inner()
                        }
                    }
                )
                TextButton(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            speechLauncher.launch(speechIntent)
                        } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !state.busy
                ) { Text("MIC", color = Green, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
                Button(
                    onClick = { vm.submit(prompt); prompt = "" },
                    enabled = prompt.isNotBlank() && !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color(0xFF07110F)),
                    shape = RoundedCornerShape(5.dp)
                ) { Text(if (state.busy) "…" else "RUN", fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
            }
            Spacer(Modifier.height(7.dp))
            Text(state.modelName, color = Dim, fontFamily = FontFamily.Monospace, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (settings) {
        AlertDialog(
            onDismissRequest = { settings = false },
            containerColor = Color(0xFF101C18),
            title = { Text("POCKET SETTINGS", color = Green, fontFamily = FontFamily.Monospace) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("LOCAL GEMMA MODEL", color = Ink, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text(state.modelName, color = Dim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    Text("Choose the Gemma 3 1B INT4 .litertlm file from your phone. The model is not bundled in the APK.", color = Dim, fontSize = 12.sp)
                    Button(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !state.busy) {
                        Text("CHOOSE MODEL FILE", fontFamily = FontFamily.Monospace)
                    }
                    if (state.modelPath != null) {
                        TextButton(onClick = { vm.loadModel() }, enabled = !state.busy) {
                            Text("LOAD MODEL", color = Green, fontFamily = FontFamily.Monospace)
                        }
                    }
                    TextButton(onClick = { debugLogExporter.launch("Pocket-debug-log.txt") }) {
                        Text("EXPORT DEBUG LOG", color = Green, fontFamily = FontFamily.Monospace)
                    }
                    Text("A startup/crash log is stored on this phone. Export it here to save or share it.", color = Dim, fontSize = 11.sp)
                    Text("Backend: " + state.backend, color = Dim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Word click sound", color = Ink, fontSize = 12.sp)
                        Switch(checked = state.clickSound, onCheckedChange = vm::setClickSound)
                    }
                    Text(state.status, color = Dim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { settings = false }) { Text("DONE", color = Green, fontFamily = FontFamily.Monospace) }
            }
        )
    }
}
