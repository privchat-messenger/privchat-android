package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import kotlinx.coroutines.launch

/**
 * La presentacion al abrir (1.18.0, docs/diseno-archivos-grandes-y-presentacion.md
 * parte 2): cinco pantallas que se pasan con el dedo o con «Siguiente», se
 * saltan con «Saltar», y una casilla «No volver a mostrar» que manda sobre
 * la preferencia. La ultima lleva la tabla frente a «las de siempre» y lo
 * que cuesta, porque una presentacion que solo vende no es de esta app.
 */
private data class Pagina(val icono: Int, val titulo: Int, val cuerpo: Int)

private val PAGINAS = listOf(
    Pagina(R.drawable.ic_red, R.string.pres_t1, R.string.pres_c1),
    Pagina(R.drawable.ic_candado, R.string.pres_t2, R.string.pres_c2),
    Pagina(R.drawable.ic_escudo, R.string.pres_t3, R.string.pres_c3),
    Pagina(R.drawable.ic_movil, R.string.pres_t4, R.string.pres_c4),
    Pagina(R.drawable.ic_verificar, R.string.pres_t5, R.string.pres_c5),
)

@Composable
fun PresentacionScreen(onCerrar: (noVolverAMostrar: Boolean) -> Unit) {
    val estado = rememberPagerState { PAGINAS.size }
    var noVolver by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val ultima = estado.currentPage == PAGINAS.size - 1
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onCerrar(noVolver) }) { Text(stringResource(R.string.pres_saltar)) }
            }
            HorizontalPager(state = estado, modifier = Modifier.weight(1f).fillMaxWidth()) { i ->
                PaginaPresentacion(PAGINAS[i], conTabla = i == PAGINAS.size - 1)
            }
            Row(
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(PAGINAS.size) { i ->
                    Box(
                        Modifier
                            .size(if (i == estado.currentPage) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == estado.currentPage) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            ),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = noVolver, onCheckedChange = { noVolver = it })
                Text(stringResource(R.string.pres_no_volver), style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = {
                    if (ultima) onCerrar(noVolver) else scope.launch { estado.animateScrollToPage(estado.currentPage + 1) }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(stringResource(if (ultima) R.string.pres_empezar else R.string.pres_siguiente))
            }
        }
    }
}

@Composable
private fun PaginaPresentacion(pagina: Pagina, conTabla: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            IconoDecorativo(pagina.icono, tam = 42.dp, tinte = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(pagina.titulo),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        if (conTabla) {
            TablaFrenteALasDeSiempre()
            Spacer(Modifier.height(14.dp))
        }
        Text(
            stringResource(pagina.cuerpo),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** La tabla honesta: cada casilla es verdad para PrivChat y, en general, para las grandes. */
@Composable
private fun TablaFrenteALasDeSiempre() {
    val filas = listOf(
        Triple(R.string.pres_f1, R.string.pres_no, R.string.pres_si),
        Triple(R.string.pres_f2, R.string.pres_no, R.string.pres_si),
        Triple(R.string.pres_f3, R.string.pres_no, R.string.pres_casi_siempre),
        Triple(R.string.pres_f4, R.string.pres_ninguno, R.string.pres_en_servidor),
        Triple(R.string.pres_f5, R.string.pres_si, R.string.pres_pocas),
        Triple(R.string.pres_f6, R.string.pres_si, R.string.pres_no),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1.5f))
            Text(
                stringResource(R.string.pres_col_privchat),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.pres_col_otras),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
        }
        for ((fila, nuestro, suyo) in filas) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(fila), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.5f))
                Text(
                    stringResource(nuestro),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(suyo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.width(0.dp))
    }
}
