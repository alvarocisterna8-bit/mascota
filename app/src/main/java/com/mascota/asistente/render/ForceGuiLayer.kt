package com.mascota.asistente.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mascota.forcegui.ForceGuiState

/** Capa flotante junto a la mascota: toast arriba, tarjeta abajo. Compacta, nunca a pantalla completa. */
@Composable
fun ForceGuiLayer(
    state: ForceGuiState,
    onDismissCard: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.toast?.let { ToastView(it) }
        state.card?.let { InfoCardView(it, onDismissCard, onOpenLink) }
    }
}
