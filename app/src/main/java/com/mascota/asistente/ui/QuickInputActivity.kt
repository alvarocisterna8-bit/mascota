package com.mascota.asistente.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mascota.asistente.MascotaApp

/** Entrada rápida por texto: fallback cuando no hay STT, o alternativa al long-press. */
class QuickInputActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var text by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { finish() },
                title = { Text("Preguntale a tu mascota") },
                text = {
                    OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, placeholder = { Text("¿Cuánto está el dólar?") })
                },
                confirmButton = {
                    TextButton(
                        enabled = text.isNotBlank(),
                        onClick = {
                            (application as MascotaApp).graph.controller?.submitText(text.trim())
                            finish()
                        },
                    ) { Text("Enviar") }
                },
                dismissButton = { TextButton(onClick = { finish() }) { Text("Cancelar") } },
            )
        }
    }
}
