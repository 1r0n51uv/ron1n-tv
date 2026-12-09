package it.ron1n.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay

/**
 * Come AsyncImage, ma se il caricamento fallisce (rete non ancora pronta al ritorno dalla Home della TV,
 * memoria scarsa, decodifica interrotta) riprova da solo con pause crescenti: senza, l'immagine restava
 * vuota finché non si riapriva la scheda.
 */
@Composable
fun RetryImage(
    model: ImageRequest,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
) {
    var attempt by remember(model.data) { mutableIntStateOf(0) }
    var failed by remember(model.data) { mutableStateOf(false) }
    LaunchedEffect(failed, attempt) {
        if (!failed || attempt >= MAX_RETRIES) return@LaunchedEffect
        delay(1_500L * (attempt + 1))
        failed = false
        attempt++
    }
    val request = remember(model, attempt) { // La chiave in memoria cambia a ogni tentativo: la richiesta risulta nuova e riparte.
        model.newBuilder().memoryCacheKey("${model.memoryCacheKey ?: model.data}#retry$attempt").build() }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        alignment = alignment,
        onError = { failed = true },
    )
}

private const val MAX_RETRIES = 6
