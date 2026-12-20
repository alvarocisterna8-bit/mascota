package com.mascota.asistente

import android.app.Application
import android.util.Log
import com.mascota.ai.AssistantBrain
import com.mascota.ai.CompositeBrain
import com.mascota.ai.DollarConnector
import com.mascota.ai.GeminiBrain
import com.mascota.ai.GeminiConfig
import com.mascota.ai.LlmBrain
import com.mascota.ai.LlmConfig
import com.mascota.ai.OkHttpFetcher
import com.mascota.asistente.assistant.AssistantController
import com.mascota.asistente.data.LlmProvider
import com.mascota.asistente.data.SettingsStore
import com.mascota.forcegui.ForceGuiGateway
import com.mascota.forcegui.ForceGuiValidator
import com.mascota.forcegui.SpriteId
import com.mascota.forcegui.StateForceGuiEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MascotaApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

/** DI manual: un solo lugar donde se cablea quién puede hablar con quién. */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsStore(app)

    // --- Force GUI: engine -> gateway. El módulo `ai` nunca ve estas dos clases. ---
    val engine = StateForceGuiEngine(scope)
    @Volatile private var skin: SpriteId = SpriteId.BLOB
    val gateway = ForceGuiGateway(
        engine = engine,
        validator = ForceGuiValidator(),
        skin = { skin },
        audit = { r ->
            if (r.issues.isNotEmpty()) {
                // Sin contenido del usuario ni de la IA en el log: solo códigos.
                Log.w("ForceGui", "issues=${r.issues.joinToString { it.code }} fallback=${r.usedFallback}")
            }
        },
    )

    // --- IA / datos en vivo ---
    private val http = OkHttpFetcher(
        OkHttpClient.Builder()
            .callTimeout(12, TimeUnit.SECONDS)
            .build(),
    )
    private val dollar = DollarConnector(http)
    val brain: AssistantBrain = CompositeBrain(
        dollar = dollar,
        llm = {
            val s = settings.current()
            when (s.llmProvider) {
                LlmProvider.GEMINI -> {
                    val endpoint = s.llmEndpoint.ifBlank { null }
                    val apiKey = s.llmApiKey.ifBlank { null }
                    if (endpoint == null && apiKey == null) null
                    else GeminiBrain(
                        http,
                        GeminiConfig(
                            endpoint = endpoint,
                            apiKey = apiKey,
                            model = s.llmModel.ifBlank { GeminiConfig.DEFAULT_MODEL },
                        ),
                    )
                }
                LlmProvider.ANTHROPIC -> {
                    if (s.llmEndpoint.isBlank()) null
                    else LlmBrain(
                        http,
                        LlmConfig(
                            endpoint = s.llmEndpoint,
                            apiKey = s.llmApiKey.ifBlank { null },
                        ),
                    )
                }
            }
        },
    )

    /** Lo publica MascotService mientras vive; lo usan QuickInputActivity y otras entradas. */
    @Volatile var controller: AssistantController? = null

    init {
        scope.launch { settings.flow.collect { skin = it.spriteId } }
    }
}
