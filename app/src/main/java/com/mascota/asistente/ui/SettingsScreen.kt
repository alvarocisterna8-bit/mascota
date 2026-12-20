package com.mascota.asistente.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mascota.ai.GeminiConfig
import com.mascota.asistente.data.AssistantSettings
import com.mascota.asistente.data.LlmProvider
import com.mascota.asistente.data.SettingsStore
import com.mascota.asistente.voice.wake.WakeNameRules
import com.mascota.forcegui.SpriteId
import kotlinx.coroutines.launch

data class PermissionState(val overlay: Boolean, val mic: Boolean, val notifications: Boolean) {
    val allGranted get() = overlay && mic && notifications
}

@Composable
fun SettingsScreen(
    store: SettingsStore,
    refreshKey: Int,
    permissions: PermissionState,
    serviceRunning: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestRuntime: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSpeakTest: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(AssistantSettings()) }
    var loaded by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var aliasDraft by remember { mutableStateOf("") }
    var nameError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        s = store.current()
        nameDraft = s.wakeWord
        aliasDraft = s.wakeAliases.joinToString(", ")
        loaded = true
    }
    if (!loaded) return

    fun save(block: (AssistantSettings) -> AssistantSettings) {
        s = block(s)
        val snapshot = s
        scope.launch { store.update { snapshot.copy(mascotX = it.mascotX, mascotY = it.mascotY, listeningPaused = it.listeningPaused) } }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mascota asistente", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        // --- permisos
        Text("Permisos ${if (permissions.allGranted) "✅" else "pendientes"}", fontWeight = FontWeight.SemiBold)
        PermRow("Mostrar sobre otras apps", permissions.overlay, "Conceder", onRequestOverlay)
        PermRow("Micrófono", permissions.mic, "Conceder", onRequestRuntime)
        PermRow("Notificaciones", permissions.notifications, "Conceder", onRequestRuntime)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStart, enabled = permissions.overlay && !serviceRunning) { Text("Activar mascota") }
            OutlinedButton(onClick = onStop, enabled = serviceRunning) { Text("Detener") }
            OutlinedButton(onClick = onSpeakTest, enabled = serviceRunning) { Text("Probar") }
        }

        // --- wake word
        Text("Palabra clave", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it; nameError = null },
            label = { Text("Nombre de tu mascota (ej. Nexo, Mochi)") },
            isError = nameError != null,
            supportingText = { nameError?.let { Text(it) } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = aliasDraft,
            onValueChange = { aliasDraft = it },
            label = { Text("Variantes de pronunciación (separadas por coma)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val err = WakeNameRules.validate(nameDraft)
            if (err != null) nameError = err
            else save {
                it.copy(
                    wakeWord = nameDraft.trim().lowercase(),
                    wakeAliases = aliasDraft.split(',').map { a -> a.trim().lowercase() }.filter { a -> a.isNotEmpty() },
                )
            }
        }) { Text("Guardar nombre") }

        Text("Sensibilidad: ${s.sensitivity}  (más alto = detecta más fácil, más falsos positivos)", fontSize = 13.sp)
        Slider(value = s.sensitivity.toFloat(), onValueChange = { v -> s = s.copy(sensitivity = v.toInt()) },
            onValueChangeFinished = { save { it } }, valueRange = 0f..100f)

        Text("Cooldown anti-falsos positivos: ${s.cooldownMs / 1000.0} s", fontSize = 13.sp)
        Slider(value = s.cooldownMs / 1000f, onValueChange = { v -> s = s.copy(cooldownMs = (v * 1000).toLong()) },
            onValueChangeFinished = { save { it } }, valueRange = 1f..10f)

        SwitchRow("Escucha continua (palabra clave)", s.continuousListening) { v -> save { it.copy(continuousListening = v) } }

        Text("Velocidad de voz: ${"%.1f".format(s.ttsRate)}×", fontSize = 13.sp)
        Slider(value = s.ttsRate, onValueChange = { v -> s = s.copy(ttsRate = v) },
            onValueChangeFinished = { save { it } }, valueRange = 0.6f..1.6f)

        Text("Aspecto", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpriteId.entries.forEach { id ->
                FilterChip(selected = s.spriteId == id, onClick = { save { it.copy(spriteId = id) } }, label = { Text(id.name.lowercase()) })
            }
        }

        Text("Cerebro conversacional (opcional)", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = s.llmProvider == LlmProvider.GEMINI,
                onClick = { save { it.copy(llmProvider = LlmProvider.GEMINI) } },
                label = { Text("Gemini") },
            )
            FilterChip(
                selected = s.llmProvider == LlmProvider.ANTHROPIC,
                onClick = { save { it.copy(llmProvider = LlmProvider.ANTHROPIC) } },
                label = { Text("Anthropic / Proxy") },
            )
        }

        if (s.llmProvider == LlmProvider.GEMINI) {
            OutlinedTextField(
                value = s.llmApiKey,
                onValueChange = { v -> save { it.copy(llmApiKey = v.trim()) } },
                label = { Text("API key de Gemini (uso personal / desarrollo)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = s.llmModel,
                onValueChange = { v -> save { it.copy(llmModel = v.trim()) } },
                label = { Text("Modelo (opcional, por defecto ${GeminiConfig.DEFAULT_MODEL})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = s.llmEndpoint,
                onValueChange = { v -> save { it.copy(llmEndpoint = v.trim()) } },
                label = { Text("URL de proxy opcional (dejar vacío para usar Google AI)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Sin API key ni proxy, la mascota igual responde cotizaciones del dólar.", fontSize = 12.sp)
        } else {
            OutlinedTextField(
                value = s.llmEndpoint,
                onValueChange = { v -> save { it.copy(llmEndpoint = v.trim()) } },
                label = { Text("URL de tu proxy compatible con /v1/messages") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = s.llmApiKey,
                onValueChange = { v -> save { it.copy(llmApiKey = v.trim()) } },
                label = { Text("API key opcional (solo desarrollo)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Sin URL, la mascota igual responde cotizaciones del dólar.", fontSize = 12.sp)
        }
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("${if (granted) "✅" else "⬜"} $label")
        if (!granted) OutlinedButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
