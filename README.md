# Mascota Virtual Asistente (Android)

Mascota flotante sobre cualquier app, con voz (push-to-talk y palabra clave configurable) y respuestas enriquecidas.
**Toda imagen/animación/tarjeta pasa obligatoriamente por Force GUI.**

> **Estado:** código base sin compilar ni probar en dispositivo (el entorno donde se generó no tiene red para bajar Gradle/Android SDK). Los tests JVM están escritos pero no se ejecutaron. Abrilo en Android Studio, sincronizá Gradle y corré `./gradlew test` antes de seguir. Las versiones de `gradle/libs.versions.toml` son de referencia: subilas a las últimas estables.

## 1. Stack y estructura

Kotlin 2 · Jetpack Compose (solo para renderizar) · `WindowManager` + Foreground Service · DataStore · OkHttp · kotlinx.serialization · Vosk (wake word offline) · `SpeechRecognizer` (STT) · `TextToSpeech` (TTS).

```
MascotaAsistente/
├─ forcegui-contract/   Kotlin/JVM puro  ← el contrato. ÚNICO lugar donde se fabrican objetos renderizables
│   Model.kt            enums cerrados (estados, emociones, sprites, íconos) + tipos Validated* (ctor internal)
│   Proposals.kt        AssistantEnvelope = lo único que la IA puede emitir (speech + card + expression + toast)
│   ForceGuiSchema.kt   JSON estricto (clave desconocida => se rechaza todo) + contrato para el prompt
│   ForceGuiValidator.kt  sanea texto, valida URLs, límites, estados permitidos a la IA
│   ForceGuiEngine.kt   interface ForceGuiEngine + StateForceGuiEngine (estado + vencimientos)
│   ForceGuiGateway.kt  puerta única IA → pantalla (+ rate limit + fallback) y SystemGui para el sistema
├─ ai/                  Kotlin/JVM puro. Sin Android, sin Compose, sin acceso al engine/gateway
│   IntentRouter, DollarConnector (DolarApi), DollarEnvelopeBuilder, LlmBrain, CompositeBrain
└─ app/                 Android
    ├─ overlay/   MascotService (FGS), OverlayController (2 ventanas), MascotTouchHandler (gestos), OverlayLifecycleOwner
    ├─ assistant/ AssistantController (máquina de estados de voz)
    ├─ voice/     SttEngine, TtsEngine, AudioFocusHelper, wake/{WakeWordDetector, WakeWordMatcher, VoskWakeWordDetector}
    ├─ render/    ForceGuiFrame, MascotView, InfoCardView, ForceGuiLayer  ← único paquete que dibuja
    ├─ data/      SettingsStore (nombre, sensibilidad, cooldown, pausa, posición…)
    └─ ui/        MainActivity (permisos/ajustes), QuickInputActivity (entrada por texto)
```

## 2. Force GUI: cómo se garantiza que la IA no se lo salta

Pipeline único: `LLM/Brain → AssistantEnvelope (dato) → ForceGuiSchema (estricto) → ForceGuiValidator → ForceGuiGateway → ForceGuiEngine (estado) → render/ (Compose, dentro de ForceGuiFrame)`.

Capas de defensa (de la más fuerte a la más blanda):

1. **Módulos.** `ai` es Kotlin puro y nunca recibe engine, gateway, `Context` ni Compose: solo *devuelve datos*. No puede dibujar aunque quiera.
2. **Tipos.** `ForceGuiEngine.render*()` solo acepta `Validated*`, cuyos constructores son `internal` al módulo del contrato. Fuera de él es imposible fabricar uno sin pasar por el validador. `FrameStamp` (sello de marco) también.
3. **Esquema sin imágenes.** No existe campo de imagen. El JSON se decodifica con `ignoreUnknownKeys = false`: si el modelo inventa `imageUrl`, `base64`, `html`… se descarta **todo** el payload y se muestra un fallback del sistema.
4. **Saneado.** Se eliminan HTML, markdown de imagen, `data:` URIs, blobs base64, caracteres de control/bidi. Ícono y sprite solo del catálogo (`IconId`, `SpriteId`); los gráficos los dibuja el renderer (sparkline desde números).
5. **Enlaces.** Solo `https`, sin credenciales, sin IP/localhost, sin extensión de imagen, opcionalmente solo hosts permitidos (`allowedLinkHosts`). Se revalida al abrir.
6. **Estados reservados.** La IA no puede fingir `LISTENING` ni `THINKING` (son del sistema). El marco muestra el origen: borde verde = sistema, azul = IA.
7. **Rate limit** de tarjetas y límites de longitud/cantidad (`ForceGuiPolicy`).
8. **Tests de arquitectura** (`ArchitectureGuardTest`): fallan el build si fuera de `render/` se usa `Image`/`Bitmap`/`painterResource`…, o si `ai` importa engine, gateway o Android.

Los tres canales de respuesta: **(a)** `speech` → TTS (sin URLs, ≤300 caracteres) · **(b)** `card`/`toast` → ficha Force GUI · **(c)** `expression` → emoción/estado de la mascota.
Estados: `idle, listening, thinking, speaking, alert, happy`.

**Datos duros no pasan por el LLM.** Las cotizaciones las arma `DollarEnvelopeBuilder` por código desde el conector, así los números no se alucinan. El LLM (opcional) solo se usa para conversación libre.

## 3. Flujos

**Pulsación larga (push-to-talk).** `MascotTouchHandler` detecta 350 ms sin mover → `onPttPress` → `AssistantController` apaga el wake word, pone `LISTENING`, `SttEngine` graba mientras mantengas apretado → al soltar `requestStop()` → transcribe → `THINKING` → `brain` → `gateway.submit` (tarjeta + emoción) → TTS (`SPEAKING`) → `IDLE`. Un nuevo long-press durante la respuesta hace *barge-in*. Arrastrar mueve la mascota (y se pega al borde); tap colapsa/expande (o cierra la tarjeta si hay una); doble tap pausa/reanuda la escucha continua.

**Palabra clave.** `VoskWakeWordDetector` corre en segundo plano con gramática restringida a *[tu nombre, alias, [unk]]* (el nombre se cambia en Ajustes, sin reentrenar). `WakeWordMatcher` aplica el umbral de confianza y la tolerancia fonética según **sensibilidad**. Al detectar: **cooldown** anti-rebote → `LISTENING` → STT hasta silencio → respuesta voz + tarjeta. Pausa rápida: acción en la notificación o doble tap (la mascota muestra 🔇). Hablá la pregunta *después* de una pequeña pausa tras el nombre.

**Ejemplo "¿cuánto está el dólar?".** `IntentRouter` → `DollarConnector` (`/v1/ambito/dolares`, respaldo `/v1/dolares`, caché 60 s, último dato guardado si no hay red) → tarjeta con compra/venta, variación, brecha vs oficial, fuente y hora + frase hablada. Trae oficial, blue y MEP; si nombrás una casa ("dólar blue") muestra el detalle de esa. Para otro país cambiá el conector (hay subdominios por país en DolarApi).

## 4. Puesta en marcha

1. Android Studio → abrir carpeta → Sync (JDK 17).
2. **Modelo Vosk:** bajá `vosk-model-small-es-0.42` de <https://alphacephei.com/vosk/models>, descomprimilo en `app/src/main/assets/model-es/` y creá ahí un archivo `uuid` con cualquier texto (lo exige `StorageService`). Sin modelo, la app funciona con long-press pero avisa que falta la palabra clave.
3. Correr en dispositivo real (el emulador no sirve para voz/overlay). Abrir la app → conceder *Mostrar sobre otras apps*, micrófono y notificaciones → **Activar mascota**.
4. (Opcional) pegar la URL de tu proxy compatible con `/v1/messages` para conversación libre. **No pongas la API key en el APK**: que viva en tu backend.

## 5. Permisos

| Permiso | Para qué | Notas |
|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Overlay | Especial: se concede en Ajustes (`ACTION_MANAGE_OVERLAY_PERMISSION`). Hay que re-chequear `canDrawOverlays` al volver. |
| `RECORD_AUDIO` | PTT y wake word | Runtime. Sin él el servicio arranca sin tipo `microphone`. |
| `FOREGROUND_SERVICE` + `_MICROPHONE` + `_SPECIAL_USE` | Servicio persistente | Android 14+ exige tipos declarados. `specialUse` requiere justificación en Play Console. |
| `POST_NOTIFICATIONS` | Notificación del servicio | Android 13+. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Cotizaciones, LLM, STT en nube | |
| `<queries>` RecognitionService / TTS_SERVICE | Visibilidad de paquetes (Android 11+) | Sin esto `isRecognitionAvailable` puede dar falso. |

Restricciones a tener presentes: el servicio con micrófono **debe iniciarse con la app visible** (Android 12+/14+); no se puede arrancar desde `BOOT_COMPLETED`; Play exige declarar el uso de micrófono en segundo plano y soportar páginas de 16 KB (verificá que los `.so` de Vosk/JNA estén alineados al subir versión); un indicador de micrófono del sistema (punto verde) se muestra siempre que se escucha. Fabricantes agresivos con la batería (Xiaomi, Huawei, Samsung) pueden matar el servicio: guiar al usuario a excluir la app de la optimización.

## 6. Manejo de errores

| Situación | Comportamiento |
|---|---|
| Sin permiso de overlay | El servicio hace `startForeground` y se detiene; la UI lo indica. |
| Sin permiso de micrófono | Toast + `ALERT`; la escucha continua no arranca. |
| Sin STT en el dispositivo | Toast + `QuickInputActivity` (entrada por texto). |
| STT: sin voz / no match | Tras wake word: vuelve a `IDLE` en silencio. En PTT: toast "No te escuché". |
| STT: red / ocupado / idioma | Toast específico; reintento con reconocedor no on-device si falta el modelo es-AR. |
| Falta modelo Vosk | Toast una vez; PTT sigue funcionando. |
| Sin red al pedir cotización | Último dato guardado marcado "sin conexión"; si no hay ninguno, mensaje de error amable. |
| Brain lanza error / timeout 15 s | Envelope de error (voz + toast), nunca excepción hacia la UI. |
| Payload de IA inválido | Fallback del sistema (`ALERT` + toast); no se renderiza nada del payload. |
| Otra app toma el audio | `AudioFocus` con ducking al hablar; el wake word se apaga mientras habla (evita auto-disparo). |

## 7. Checklist de pruebas en dispositivo real

**Overlay**
- [ ] Concedo overlay → aparece la mascota sobre Chrome, YouTube y la pantalla de inicio.
- [ ] Arrastrar: sigue el dedo sin saltos; al soltar se pega al borde; la posición persiste tras reiniciar el servicio.
- [ ] Rotar pantalla: queda dentro de los límites.
- [ ] Tap colapsa/expande; con tarjeta abierta, tap la cierra. La tarjeta se ubica arriba/abajo según la mitad de pantalla y no tapa la app entera.
- [ ] Teclado abierto, barra de gestos y notch no la dejan inalcanzable.

**Pulsación larga**
- [ ] Mantener 350 ms → vibración + estado `listening` (aro azul). Soltar → `thinking` → tarjeta + voz.
- [ ] Mover el dedo durante el long-press NO arrastra. Soltar muy rápido tras empezar no deja la grabación colgada.
- [ ] "no sé cuánto está el dólar" → tarjeta con cotización, variación, fuente y hora, y voz coherente con la tarjeta.
- [ ] Long-press mientras habla → corta la voz y vuelve a escuchar (barge-in).
- [ ] Modo avión: usa último dato / mensaje de error, sin crashear.

**Palabra clave**
- [ ] Con la app en segundo plano y pantalla bloqueada/encendida, decir el nombre → `listening` → responder.
- [ ] Cambiar el nombre en Ajustes (ej. "Mochi") → activa con el nuevo y deja de activar con el viejo.
- [ ] Falsos positivos: 10 min con TV/conversación de fondo; ajustar sensibilidad y cooldown. Nombres de ≥2 sílabas y ≥5 letras rinden mejor.
- [ ] Cooldown: decir el nombre 3 veces seguidas no abre 3 sesiones.
- [ ] La mascota hablando NO se auto-activa.
- [ ] Pausar (notificación y doble tap): deja de reaccionar, muestra 🔇, el punto verde del micrófono desaparece; reanudar vuelve a escuchar.
- [ ] Llamada entrante / otra app usando el micrófono: no crashea, mensaje "micrófono ocupado".

**Force GUI**
- [ ] `./gradlew :forcegui-contract:test :ai:test :app:testDebugUnitTest` en verde (incluye guardas de arquitectura).
- [ ] Forzar un payload malicioso (p. ej. desde un `FakeBrain` que devuelva `{"speech":"x","imageUrl":"https://…"}`): se ve el fallback del sistema y no aparece ninguna imagen.
- [ ] Toda vista en pantalla tiene marco (verde = sistema, azul = IA).

**Batería / sistema**
- [ ] 1 h de escucha continua: medir consumo en Ajustes → Batería. Excluir de optimización si el sistema mata el servicio.
- [ ] Android 12, 13, 14 y 15: el servicio arranca, la notificación aparece, no hay `ForegroundServiceStartNotAllowedException`.
- [ ] Reiniciar el teléfono: el servicio NO arranca solo (por diseño); abrir la app y activar.

## 8. Decisiones y límites a conocer

- **Wake word con Vosk:** el nombre debe existir en el vocabulario del modelo; si no (logcat "missing in vocabulary"), usá variantes que sí existan. Para precisión de producto considerá Porcupine/openWakeWord detrás de la misma interfaz `WakeWordDetector`.
- `SpeechRecognizer` puede emitir un *beep* al iniciar en algunos dispositivos; no es desactivable de forma fiable.
- `variacion` de DolarApi se interpreta como porcentaje diario; verificalo contra la fuente antes de publicar.
- Entrada rápida por texto: hoy es fallback y se abre desde el servicio; podés ligarla a otro gesto (p. ej. doble tap largo).
- Privacidad: el audio del wake word nunca sale del dispositivo; el STT puede usar la nube si no hay modelo on-device. Informalo en tu política de privacidad.
