package com.mascota.asistente.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mascota.ai.GeminiConfig
import com.mascota.asistente.data.AssistantSettings
import com.mascota.asistente.data.LlmProvider
import com.mascota.asistente.data.SettingsStore
import com.mascota.asistente.voice.wake.WakeNameRules
import com.mascota.forcegui.SpriteId
import kotlinx.coroutines.launch

// Paleta alineada al marco visual de Force GUI (verde = sistema, azul = IA).
private val FgBg = Color(0xFFF3F6FB)
private val FgSurface = Color(0xFAFFFFFF)
private val FgInk = Color(0xFF1B1B2F)
private val FgMuted = Color(0xFF667085)
private val FgSystem = Color(0xFF3DBE8B)
private val FgAi = Color(0xFF5B8DEF)
private val FgWarning = Color(0xFFF59E0B)
private val FgDivider = Color(0xFFE6ECF5)

data class PermissionState(val overlay: Boolean, val mic: Boolean, val notifications: Boolean) {
    val allGranted get() = overlay && mic && notifications
    val grantedCount get() = listOf(overlay, mic, notifications).count { it }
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
    var nameSaved by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }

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
        scope.launch {
            store.update {
                snapshot.copy(
                    mascotX = it.mascotX,
                    mascotY = it.mascotY,
                    listeningPaused = it.listeningPaused,
                )
            }
        }
    }

    val aiReady = when (s.llmProvider) {
        LlmProvider.GEMINI -> s.llmApiKey.isNotBlank() || s.llmEndpoint.isNotBlank()
        LlmProvider.ANTHROPIC -> s.llmEndpoint.isNotBlank()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(FgBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // --- 1. Cabecera y estado general
        ForceMenuCard(accent = FgSystem) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Mascota asistente",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = FgInk,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Se oculta en reposo y sube desde abajo al llamarla",
                        fontSize = 12.sp,
                        color = FgMuted,
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    label = if (serviceRunning) "Activa" else "Detenida",
                    dotColor = if (serviceRunning) FgSystem else FgMuted,
                    bgColor = if (serviceRunning) FgSystem.copy(alpha = 0.14f) else FgDivider,
                    textColor = if (serviceRunning) Color(0xFF15803D) else FgMuted,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    label = if (permissions.allGranted) "Permisos listos" else "Permisos ${permissions.grantedCount}/3",
                    dotColor = if (permissions.allGranted) FgSystem else FgWarning,
                    bgColor = if (permissions.allGranted) FgSystem.copy(alpha = 0.12f) else FgWarning.copy(alpha = 0.15f),
                    textColor = if (permissions.allGranted) Color(0xFF15803D) else Color(0xFFB45309),
                )
                StatusPill(
                    label = if (aiReady) "IA lista" else "Solo dólar",
                    dotColor = if (aiReady) FgAi else FgMuted,
                    bgColor = if (aiReady) FgAi.copy(alpha = 0.14f) else FgDivider,
                    textColor = if (aiReady) Color(0xFF1D4ED8) else FgMuted,
                )
            }

            HorizontalDivider(color = FgDivider, thickness = 1.dp)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onStart,
                    enabled = permissions.overlay && !serviceRunning,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FgSystem, contentColor = Color.White),
                ) {
                    Text("Activar", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onStop,
                    enabled = serviceRunning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Detener")
                }
                OutlinedButton(
                    onClick = onSpeakTest,
                    enabled = serviceRunning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Probar")
                }
            }
        }

        // --- 2. Permisos
        ForceMenuCard(accent = FgSystem) {
            SectionHeader(
                title = "Permisos",
                badge = if (permissions.allGranted) "3/3" else "${permissions.grantedCount}/3",
                accent = if (permissions.allGranted) FgSystem else FgWarning,
            )
            PermRow("Mostrar sobre otras apps", permissions.overlay, "Conceder", onRequestOverlay)
            HorizontalDivider(color = FgDivider, thickness = 1.dp)
            PermRow("Micrófono", permissions.mic, "Conceder", onRequestRuntime)
            HorizontalDivider(color = FgDivider, thickness = 1.dp)
            PermRow("Notificaciones", permissions.notifications, "Conceder", onRequestRuntime)
        }

        // --- 3. Palabra clave y voz
        ForceMenuCard(accent = FgSystem) {
            SectionHeader(title = "Palabra clave y voz", badge = "SISTEMA", accent = FgSystem)

            OutlinedTextField(
                value = nameDraft,
                onValueChange = {
                    nameDraft = it
                    nameError = null
                    nameSaved = false
                },
                label = { Text("Nombre de tu mascota (ej. Nexo, Mochi)") },
                isError = nameError != null,
                supportingText = {
                    when {
                        nameError != null -> Text(nameError!!)
                        nameSaved -> Text("Guardado correctamente", color = Color(0xFF15803D))
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = aliasDraft,
                onValueChange = {
                    aliasDraft = it
                    nameSaved = false
                },
                label = { Text("Variantes de pronunciación (por coma)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val err = WakeNameRules.validate(nameDraft)
                    if (err != null) {
                        nameError = err
                        nameSaved = false
                    } else {
                        save {
                            it.copy(
                                wakeWord = nameDraft.trim().lowercase(),
                                wakeAliases = aliasDraft.split(',').map { a -> a.trim().lowercase() }.filter { a -> a.isNotEmpty() },
                            )
                        }
                        nameSaved = true
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FgInk, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Guardar nombre", fontWeight = FontWeight.SemiBold)
            }

            HorizontalDivider(color = FgDivider, thickness = 1.dp)

            SliderSetting(
                label = "Sensibilidad de detección",
                valueText = "${s.sensitivity}%",
                hint = "Más alto detecta más fácil, pero puede activarse por error",
                value = s.sensitivity.toFloat(),
                range = 0f..100f,
                accent = FgSystem,
                onValueChange = { v -> s = s.copy(sensitivity = v.toInt()) },
                onValueChangeFinished = { save { it } },
            )

            SliderSetting(
                label = "Espera entre activaciones",
                valueText = "${"%.1f".format(s.cooldownMs / 1000.0)} s",
                hint = "Evita disparos seguidos al decir el nombre",
                value = s.cooldownMs / 1000f,
                range = 1f..10f,
                accent = FgSystem,
                onValueChange = { v -> s = s.copy(cooldownMs = (v * 1000).toLong()) },
                onValueChangeFinished = { save { it } },
            )

            SliderSetting(
                label = "Velocidad de voz",
                valueText = "${"%.1f".format(s.ttsRate)}×",
                hint = null,
                value = s.ttsRate,
                range = 0.6f..1.6f,
                accent = FgSystem,
                onValueChange = { v -> s = s.copy(ttsRate = v) },
                onValueChangeFinished = { save { it } },
            )

            HorizontalDivider(color = FgDivider, thickness = 1.dp)

            SwitchRow(
                label = "Escucha continua (palabra clave)",
                subtitle = "Activa la mascota cuando escuchás su nombre",
                checked = s.continuousListening,
                accent = FgSystem,
            ) { v -> save { it.copy(continuousListening = v) } }
        }

        // --- 4. Aspecto
        ForceMenuCard(accent = FgSystem) {
            SectionHeader(title = "Aspecto", badge = "SISTEMA", accent = FgSystem)
            Text("Elegí la forma de tu mascota", fontSize = 12.sp, color = FgMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpriteId.entries.forEach { id ->
                    val selected = s.spriteId == id
                    FilterChip(
                        selected = selected,
                        onClick = { save { it.copy(spriteId = id) } },
                        label = { Text(id.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = FgSystem.copy(alpha = 0.16f),
                            selectedLabelColor = FgInk,
                        ),
                    )
                }
            }
        }

        // --- 5. Cerebro conversacional (marco azul = IA)
        ForceMenuCard(accent = FgAi) {
            SectionHeader(title = "Cerebro conversacional", badge = "IA", accent = FgAi)
            Text(
                "Elegí el motor para responder preguntas generales. Las cotizaciones del dólar siguen funcionando siempre.",
                fontSize = 12.sp,
                color = FgMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.llmProvider == LlmProvider.GEMINI,
                    onClick = { save { it.copy(llmProvider = LlmProvider.GEMINI) } },
                    label = { Text("Gemini") },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = FgAi.copy(alpha = 0.16f),
                        selectedLabelColor = FgInk,
                    ),
                )
                FilterChip(
                    selected = s.llmProvider == LlmProvider.ANTHROPIC,
                    onClick = { save { it.copy(llmProvider = LlmProvider.ANTHROPIC) } },
                    label = { Text("Anthropic / Proxy") },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = FgAi.copy(alpha = 0.16f),
                        selectedLabelColor = FgInk,
                    ),
                )
            }

            if (s.llmProvider == LlmProvider.GEMINI) {
                OutlinedTextField(
                    value = s.llmApiKey,
                    onValueChange = { v -> save { it.copy(llmApiKey = v.trim()) } },
                    label = { Text("API key de Gemini") },
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            if (showApiKey) "Ocultar" else "Ver",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FgAi,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showApiKey = !showApiKey }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.llmModel,
                    onValueChange = { v -> save { it.copy(llmModel = v.trim()) } },
                    label = { Text("Modelo (por defecto ${GeminiConfig.DEFAULT_MODEL})") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.llmEndpoint,
                    onValueChange = { v -> save { it.copy(llmEndpoint = v.trim()) } },
                    label = { Text("URL de proxy opcional") },
                    supportingText = { Text("Dejalo vacío para conectar directo a Google AI.") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = s.llmEndpoint,
                    onValueChange = { v -> save { it.copy(llmEndpoint = v.trim()) } },
                    label = { Text("URL de tu proxy (/v1/messages)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.llmApiKey,
                    onValueChange = { v -> save { it.copy(llmApiKey = v.trim()) } },
                    label = { Text("API key opcional (solo desarrollo)") },
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            if (showApiKey) "Ocultar" else "Ver",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FgAi,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showApiKey = !showApiKey }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FgAi.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    if (aiReady) "Todo listo: la IA responde usando el contrato seguro de Force GUI."
                    else "Sin clave ni proxy, la mascota igual responde cotizaciones del dólar.",
                    fontSize = 12.sp,
                    color = FgInk,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ForceMenuCard(
    accent: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(4.dp, shape)
            .clip(shape)
            .background(FgSurface)
            .border(1.5.dp, accent.copy(alpha = 0.78f), shape),
    ) {
        CompositionLocalProvider(LocalContentColor provides FgInk) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, badge: String, accent: Color) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FgInk)
        Box(
            Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(badge, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
        }
    }
}

@Composable
private fun StatusPill(label: String, dotColor: Color, bgColor: Color, textColor: Color) {
    Row(
        Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bgColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = textColor)
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (granted) FgSystem else FgWarning),
            )
            Spacer(Modifier.width(10.dp))
            Text(label, fontSize = 14.sp, color = FgInk)
        }
        if (granted) {
            Text("Listo", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF15803D))
        } else {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(action, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SliderSetting(
    label: String,
    valueText: String,
    hint: String?,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FgInk)
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(valueText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FgInk)
            }
        }
        if (hint != null) Text(hint, fontSize = 11.sp, color = FgMuted)
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = FgDivider,
            ),
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FgInk)
            Text(subtitle, fontSize = 11.sp, color = FgMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
            ),
        )
    }
}
