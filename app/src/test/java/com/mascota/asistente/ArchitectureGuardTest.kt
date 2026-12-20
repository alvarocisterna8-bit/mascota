package com.mascota.asistente

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guardarraíles de arquitectura de Force GUI, verificados sobre el código fuente en cada build:
 *  1. Solo el paquete `render` puede dibujar imágenes/bitmaps/íconos de recursos.
 *  2. El módulo `ai` no puede importar el engine, el gateway ni nada de Android.
 */
class ArchitectureGuardTest {
    private fun kotlinFiles(dir: File) =
        dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `only the render package may draw images`() {
        val forbidden = listOf(
            "androidx.compose.foundation.Image", "ImageView", "BitmapFactory", "painterResource",
            "ImageBitmap", "ImageVector", "AsyncImage", "coil", "drawImage(", "setImageBitmap",
        )
        val offenders = kotlinFiles(File("src/main/java"))
            .filterNot { it.invariantSeparatorsPath.contains("/asistente/render/") }
            .flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    if (forbidden.any { line.contains(it) }) "${f.name}:${i + 1}" else null
                }
            }
        assertTrue("Fuera de render/ se usan APIs de imagen: $offenders", offenders.isEmpty())
    }

    @Test
    fun `ai module cannot reach the engine, the gateway or android`() {
        val forbidden = listOf(
            "import com.mascota.forcegui.ForceGuiEngine",
            "import com.mascota.forcegui.StateForceGuiEngine",
            "import com.mascota.forcegui.ForceGuiGateway",
            "import com.mascota.forcegui.SystemGui",
            "import android.",
            "import androidx.",
        )
        val aiDir = File("../ai/src/main")
        assertTrue("No se encontró el módulo ai en ${aiDir.absolutePath}", aiDir.exists())
        val offenders = kotlinFiles(aiDir).flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                if (forbidden.any { line.trim().startsWith(it) }) "${f.name}:${i + 1}" else null
            }
        }
        assertTrue("El módulo ai importa APIs prohibidas: $offenders", offenders.isEmpty())
    }
}
