package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.apariencia.Acento
import es.secureaudit.privchat.apariencia.Animaciones
import es.secureaudit.privchat.apariencia.Apariencia
import es.secureaudit.privchat.apariencia.ColorBurbuja
import es.secureaudit.privchat.apariencia.Densidad
import es.secureaudit.privchat.apariencia.FormatoHora
import es.secureaudit.privchat.apariencia.FormaBurbuja
import es.secureaudit.privchat.apariencia.Tema
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.ui.theme.LocalApariencia
import es.secureaudit.privchat.ui.theme.LocalCambiarApariencia

/**
 * Ajustes → Apariencia (fase 3 de docs/diseno-apariencia.md, §5): el tema y,
 * desde la 2.29.0, letra, densidad, forma y color de las burbujas, fondo de
 * chat por defecto, animaciones y vista previa en la lista. Arriba, una
 * muestra en vivo con lo elegido. Cada valor por defecto es lo que se veía
 * antes: quien no toca nada no nota nada.
 *
 * El tema llega por [tema]/[onSetTema], como siempre; el resto se lee de
 * [LocalApariencia] y se guarda con [LocalCambiarApariencia] (la raíz).
 */
@Composable
internal fun AjustesApariencia(tema: String, onSetTema: (String) -> Unit) {
    val a = LocalApariencia.current
    val cambiar = LocalCambiarApariencia.current

    // La muestra no va aquí: la pinta AjustesScreen fija arriba, fuera de lo
    // que se desplaza, para ver el cambio al instante (O35, usuario 13-11).

    // Tema. Oscuro, Claro y Sistema en el orden de siempre; Negro detrás.
    Card {
        Text(stringResource(R.string.apariencia_tema), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Fichas(
            listOf(
                Preferences.TEMA_OSCURO to R.string.identity_tema_oscuro,
                Preferences.TEMA_CLARO to R.string.identity_tema_claro,
                Preferences.TEMA_SISTEMA to R.string.identity_tema_sistema,
                Tema.NEGRO.texto to R.string.identity_tema_negro,
            ),
            tema,
            onSetTema,
        )
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_tema_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_letra), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        FichasTexto(
            Apariencia.LETRAS.map { it to "$it %" },
            a.letra,
        ) { cambiar(a.copy(letra = it)) }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_letra_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_densidad), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Fichas(
            listOf(
                Densidad.COMODA to R.string.apariencia_densidad_comoda,
                Densidad.COMPACTA to R.string.apariencia_densidad_compacta,
            ),
            a.densidad,
        ) { cambiar(a.copy(densidad = it)) }
    }
    Spacer(Modifier.height(12.dp))

    // 24 h o a. m./p. m.: medio mundo usa uno y medio el otro (23-12-2026).
    Card {
        Text(stringResource(R.string.apariencia_hora), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Fichas(
            listOf(
                FormatoHora.SISTEMA to R.string.apariencia_hora_sistema,
                FormatoHora.H24 to R.string.apariencia_hora_24,
                FormatoHora.H12 to R.string.apariencia_hora_12,
            ),
            a.hora,
        ) { cambiar(a.copy(hora = it)) }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_hora_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_burbujas), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Fichas(
            listOf(
                FormaBurbuja.REDONDEADA to R.string.apariencia_burbuja_redondeada,
                FormaBurbuja.SUAVE to R.string.apariencia_burbuja_suave,
                FormaBurbuja.RECTA to R.string.apariencia_burbuja_recta,
                FormaBurbuja.SIN_COLA to R.string.apariencia_burbuja_sin_cola,
            ),
            a.burbuja,
        ) { cambiar(a.copy(burbuja = it)) }
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_acento), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        val oscuroAcento = MaterialTheme.colorScheme.background.luminanciaBajaAjustes()
        FilaFlexible {
            for (c in Acento.entries) {
                MuestraColor(Color(c.color(oscuroAcento)), stringResource(nombreAcento(c)), a.acento == c, aro = MaterialTheme.colorScheme.onSurface, marca = Color(c.sobre(oscuroAcento))) {
                    cambiar(a.copy(acento = c))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_acento_hint))
    }
    Spacer(Modifier.height(12.dp))

    // El color del icono (19-11-2026): aparte del de la app. En Android es el
    // icono del lanzador, un alias por color. Tocar solo guarda: el lanzador
    // se conmuta unos segundos después de irse la persona (Disfraz.aplicarColor).
    Card {
        Text(stringResource(R.string.apariencia_icono), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        FilaFlexible {
            for (c in Acento.entries) {
                MuestraIcono(c, stringResource(nombreAcento(c)), a.icono == c) { cambiar(a.copy(icono = c)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_icono_hint))
        if (es.secureaudit.privchat.disfraz.Disfraz.puestoUi.value) {
            Spacer(Modifier.height(4.dp))
            Explicacion(stringResource(R.string.apariencia_icono_disfraz))
        }
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_color), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        val oscuro = MaterialTheme.colorScheme.background.luminanciaBajaAjustes()
        FilaFlexible {
            for (c in ColorBurbuja.entries) {
                MuestraColor(Color(c.colorFondo(oscuro)), stringResource(nombreColor(c)), a.colorPropio == c) {
                    cambiar(a.copy(colorPropio = c))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_color_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        Text(stringResource(R.string.apariencia_fondo), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        FilaFlexible {
            FondoNinguno(a.fondo == null) { cambiar(a.copy(fondo = null)) }
            for (token in FondosChat.TOKENS) {
                MuestraFondo(token, token == a.fondo, tam = 52.dp) { cambiar(a.copy(fondo = token)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_fondo_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        FilaConInterruptor(stringResource(R.string.apariencia_animaciones), a.animaciones == Animaciones.REDUCIDAS) {
            cambiar(a.copy(animaciones = if (it) Animaciones.REDUCIDAS else Animaciones.NORMALES))
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_animaciones_hint))
    }
    Spacer(Modifier.height(12.dp))

    Card {
        FilaConInterruptor(stringResource(R.string.apariencia_previa), a.vistaPrevia) {
            cambiar(a.copy(vistaPrevia = it))
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_previa_hint))
    }
    Spacer(Modifier.height(12.dp))

    // O78: la línea del estado de Tor bajo la barra de la lista.
    Card {
        FilaConInterruptor(stringResource(R.string.apariencia_estado_tor), a.estadoTor) {
            cambiar(a.copy(estadoTor = it))
        }
        Spacer(Modifier.height(6.dp))
        Explicacion(stringResource(R.string.apariencia_estado_tor_hint))
    }
    Spacer(Modifier.height(12.dp))

    // Restablecer: todo a lo de antes, tema incluido («Sistema»). No hay nada
    // que perder salvo la propia elección, así que no pide confirmación.
    TextButton(
        onClick = { cambiar(Apariencia()) },
        enabled = a != Apariencia(),
    ) { Text(stringResource(R.string.apariencia_restablecer)) }
}

/**
 * La muestra en vivo: dos burbujas, la mía con respuesta, una reacción y la
 * hora, sobre el fondo elegido, con la forma, el color, la densidad y la letra
 * de ahora. Es también lo que se captura para comparar plataformas.
 */
@Composable
internal fun MuestraApariencia() {
    val a = LocalApariencia.current
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .fondoDeChat(a.fondo)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(a.densidad.separacion.dp),
        ) {
            BurbujaMuestra(saliente = false, texto = stringResource(R.string.apariencia_muestra_suya), hora = LocalApariencia.current.hora.let { es.secureaudit.p2pmsg.comun.FormatoDeHora.deMinutos(10 * 60 + 41) })
            BurbujaMuestra(
                saliente = true,
                texto = stringResource(R.string.apariencia_muestra_mia),
                hora = LocalApariencia.current.hora.let { es.secureaudit.p2pmsg.comun.FormatoDeHora.deMinutos(10 * 60 + 42) },
                cita = stringResource(R.string.apariencia_muestra_suya),
                reaccion = "👍",
            )
        }
    }
}

@Composable
private fun BurbujaMuestra(saliente: Boolean, texto: String, hora: String, cita: String? = null, reaccion: String? = null) {
    val densidad = LocalApariencia.current.densidad
    ConColorPropio(saliente) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (saliente) Alignment.End else Alignment.Start) {
            Surface(
                color = if (saliente) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = formaBurbuja(saliente),
                modifier = Modifier.widthIn(max = 260.dp),
            ) {
                Column(Modifier.padding(horizontal = densidad.burbujaH.dp, vertical = densidad.burbujaV.dp)) {
                    if (cita != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                cita,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(texto, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        hora,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
            if (reaccion != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(reaccion, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaFlexible(contenido: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { contenido() }
}

@Composable
private fun <T> Fichas(opciones: List<Pair<T, Int>>, actual: T, alElegir: (T) -> Unit) {
    FichasTexto(opciones.map { (v, r) -> v to stringResource(r) }, actual, alElegir)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> FichasTexto(opciones: List<Pair<T, String>>, actual: T, alElegir: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((valor, etiqueta) in opciones) {
            FilterChip(
                selected = actual == valor,
                onClick = { alElegir(valor) },
                label = { Text(etiqueta) },
            )
        }
    }
}

@Composable
private fun Explicacion(texto: String) {
    Text(
        text = texto,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun FilaConInterruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(texto, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = valor, onCheckedChange = alCambiar)
    }
}

/** Un círculo del color de la burbuja; el elegido, con un aro y la marca. */
@Composable
private fun MuestraColor(
    color: Color,
    nombre: String,
    elegido: Boolean,
    // En las muestras del color de la app (O4) el aro y la marca no pueden ser
    // `primary`: en la muestra elegida, que ES `primary`, no se verían.
    aro: Color = MaterialTheme.colorScheme.primary,
    marca: Color = MaterialTheme.colorScheme.primary,
    alPulsar: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (elegido) 3.dp else 1.dp,
                color = if (elegido) aro else MaterialTheme.colorScheme.outline,
                shape = CircleShape,
            )
            .clickable(onClick = alPulsar)
            .semantics {
                contentDescription = nombre
                role = Role.RadioButton
                selected = elegido
            },
        contentAlignment = Alignment.Center,
    ) {
        if (elegido) IconoDecorativo(R.drawable.ic_marca, tam = 20.dp, tinte = marca)
    }
}

/**
 * El icono de la app con la burbuja de [color]: el mismo dibujo del
 * lanzador (fondo oscuro y la capa de delante de ese color), recortado en
 * un cuadrado redondeado como lo enseñan casi todos los lanzadores.
 */
@Composable
private fun MuestraIcono(color: Acento, nombre: String, elegido: Boolean, alPulsar: () -> Unit) {
    // El elegido, con un aro del color de la app SEPARADO del icono: un marco
    // pegado al icono, que es oscuro, no se veía en el tema claro (visto en el
    // simulador del iPhone el 20-11).
    Box(
        Modifier
            .size(56.dp)
            .border(
                width = 2.5.dp,
                color = if (elegido) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(16.dp),
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = alPulsar)
            .semantics {
                contentDescription = nombre
                role = Role.RadioButton
                selected = elegido
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(45.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF14181D)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(frenteIcono(color)),
                contentDescription = null,
                modifier = Modifier.requiredSize(72.dp),
            )
        }
    }
}

/** La capa de delante del icono de cada color (res/drawable/ic_launcher_foreground*.xml). */
private fun frenteIcono(c: Acento): Int = when (c) {
    Acento.VERDE -> R.drawable.ic_launcher_foreground
    Acento.AZUL -> R.drawable.ic_launcher_foreground_azul
    Acento.VIOLETA -> R.drawable.ic_launcher_foreground_violeta
    Acento.ROSA -> R.drawable.ic_launcher_foreground_rosa
    Acento.AMBAR -> R.drawable.ic_launcher_foreground_ambar
}

/** «Ninguno»: el fondo del tema, sin nada encima. */
@Composable
private fun FondoNinguno(elegido: Boolean, alPulsar: () -> Unit) {
    val nombre = stringResource(R.string.fondo_none)
    Box(
        Modifier
            .size(52.dp)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(12.dp))
            .border(
                width = if (elegido) 2.dp else 1.dp,
                color = if (elegido) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = alPulsar)
            .semantics {
                contentDescription = nombre
                role = Role.RadioButton
                selected = elegido
            },
        contentAlignment = Alignment.Center,
    ) {
        if (elegido) {
            IconoDecorativo(R.drawable.ic_marca, tam = 20.dp, tinte = MaterialTheme.colorScheme.primary)
        } else {
            Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** El color de la app (O4) se nombra como los de las burbujas. */
private fun nombreAcento(c: Acento): Int = when (c) {
    Acento.VERDE -> R.string.apariencia_color_verde
    Acento.AZUL -> R.string.apariencia_color_azul
    Acento.VIOLETA -> R.string.apariencia_color_violeta
    Acento.ROSA -> R.string.apariencia_color_rosa
    Acento.AMBAR -> R.string.apariencia_color_ambar
}

private fun nombreColor(c: ColorBurbuja): Int = when (c) {
    ColorBurbuja.VERDE -> R.string.apariencia_color_verde
    ColorBurbuja.AZUL -> R.string.apariencia_color_azul
    ColorBurbuja.VIOLETA -> R.string.apariencia_color_violeta
    ColorBurbuja.ROSA -> R.string.apariencia_color_rosa
    ColorBurbuja.AMBAR -> R.string.apariencia_color_ambar
    ColorBurbuja.GRAFITO -> R.string.apariencia_color_grafito
}

private fun Color.luminanciaBajaAjustes(): Boolean = (red * 0.2126f + green * 0.7152f + blue * 0.0722f) < 0.5f
