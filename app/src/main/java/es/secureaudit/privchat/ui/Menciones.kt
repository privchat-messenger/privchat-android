package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import es.secureaudit.p2pmsg.protocol.Grupo
import es.secureaudit.p2pmsg.protocol.TextPayload
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.MencionUi
import es.secureaudit.privchat.chat.MiembroGrupoUi

/*
 * Menciones y permisos de grupo (1.19.0, docs/diseno-grupos-moderacion.md).
 * Todo lo de aqui es interfaz: lo que viaja lo decide el motor.
 */

/**
 * Las menciones que hay en un texto ya escrito: cada `@Nombre` de un miembro
 * activo, con los nombres mas largos primero para que «@Ana María» no se
 * quede en «@Ana». Escribirlo a mano vale igual que elegirlo de la lista.
 * Los tramos son en unidades UTF-16, como pide [TextPayload.Mencion].
 */
fun detectarMenciones(
    texto: String,
    miembros: List<MiembroGrupoUi>,
    /** La palabra de «@todos» en el idioma de quien escribe. */
    palabraTodos: String = "todos",
): List<TextPayload.Mencion> {
    // «@todos» (1.21.0) va delante de todo: viaja como el peer_id de ceros y
    // cada receptor lo pinta con SU palabra, igual que con los nombres.
    val candidatos = (
        listOf(MiembroGrupoUi(Grupo.MENCION_TODOS, palabraTodos, "activo", esAdmin = false, tieneSesion = true)) +
            miembros
        )
        .filter { it.estado == "activo" && !it.nombre.isNullOrBlank() }
        .sortedByDescending { it.nombre!!.length }
    val ocupados = mutableListOf<IntRange>()
    val out = mutableListOf<TextPayload.Mencion>()
    for (m in candidatos) {
        val aguja = "@" + m.nombre
        if (aguja.length > 255) continue
        var desde = 0
        while (true) {
            val i = texto.indexOf(aguja, desde)
            if (i < 0) break
            val fin = i + aguja.length
            val rango = i until fin
            // Palabra entera: lo que sigue no es letra ni numero, y el tramo
            // no pisa una mencion mas larga ya contada.
            val entera = fin >= texto.length || !texto[fin].isLetterOrDigit()
            if (entera && ocupados.none { it.first <= rango.last && rango.first <= it.last }) {
                ocupados.add(rango)
                out.add(TextPayload.Mencion(m.peerId, i, aguja.length))
            }
            desde = i + 1
        }
    }
    return out.sortedBy { it.inicio }.take(TextPayload.MAX_MENCIONES)
}

/**
 * El cuerpo con las menciones pintadas: cada tramo se sustituye por «@» +
 * el nombre local (o [tu] si me apunta y no tengo nombre de perfil), en
 * color y negrita; los enlaces del resto del texto siguen siendo tocables.
 */
fun textoConMenciones(
    body: String,
    menciones: List<MencionUi>,
    tu: String,
    /** La palabra de «@todos» en el idioma de quien lee. */
    todos: String,
    colorMencion: Color,
    colorEnlace: Color,
    onEnlace: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    var ultimo = 0
    for (m in menciones.sortedBy { it.inicio }) {
        if (m.inicio < ultimo || m.fin > body.length || m.fin <= m.inicio) continue
        append(textoConEnlaces(body.substring(ultimo, m.inicio), colorEnlace, onEnlace))
        val nombre = when {
            m.esTodos -> todos
            m.soyYo && m.nombre.isBlank() -> tu
            else -> m.nombre
        }
        withStyle(SpanStyle(color = colorMencion, fontWeight = FontWeight.SemiBold)) { append("@$nombre") }
        ultimo = m.fin
    }
    append(textoConEnlaces(body.substring(ultimo), colorEnlace, onEnlace))
}

/**
 * La lista de miembros al teclear «@» (al principio o tras un espacio),
 * filtrada por lo escrito detras; tocar uno lo inserta con un espacio.
 * Como mucho cinco, y solo miembros activos con nombre (yo no me menciono).
 */
@Composable
fun SugerenciasMencion(
    texto: String,
    miembros: List<MiembroGrupoUi>,
    palabraTodos: String,
    onElegir: (String) -> Unit,
) {
    val arroba = texto.lastIndexOf('@')
    if (arroba < 0) return
    if (arroba > 0 && !texto[arroba - 1].isWhitespace()) return
    val consulta = texto.substring(arroba + 1)
    if (consulta.length > 24 || consulta.contains('\n')) return
    // «@todos» el primero: es lo que más se usa y lo que menos se teclea.
    val candidatos = (
        listOf(MiembroGrupoUi(Grupo.MENCION_TODOS, palabraTodos, "activo", esAdmin = false, tieneSesion = true)) +
            miembros
        )
        .filter { it.estado == "activo" && !it.nombre.isNullOrBlank() && it.nombre!!.startsWith(consulta, ignoreCase = true) }
        .take(5)
    if (candidatos.isEmpty()) return
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        for (c in candidatos) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onElegir(texto.substring(0, arroba) + "@" + c.nombre + " ") }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PeerAvatar(c.peerId, c.nombre!!, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "@" + c.nombre,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Los permisos granulares del grupo (solo el admin): cinco conmutadores,
 * cada uno «todos» o «solo admin y moderadores». Lo que sale es la mascara
 * de bits Grupo.PERMISO_*, que el motor firma y reparte.
 */
@Composable
fun PermisosDialog(actual: Int, onGuardar: (Int) -> Unit, onDismiss: () -> Unit) {
    var flags by remember(actual) { mutableIntStateOf(actual) }
    val filas = listOf(
        Grupo.PERMISO_ESCRIBIR to R.string.permisos_escribir,
        Grupo.PERMISO_ENCUESTAS to R.string.permisos_encuestas,
        Grupo.PERMISO_REACCIONAR to R.string.permisos_reaccionar,
        Grupo.PERMISO_EDITAR to R.string.permisos_editar,
        // Empezar llamadas de grupo (docs/diseno-llamadas-grupo-y-directos.md §6.1); unirse no se cierra.
        Grupo.PERMISO_LLAMADAS to R.string.permisos_llamadas,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.permisos_titulo)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.permisos_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                for ((bit, etiqueta) in filas) {
                    val cerrado = flags and bit != 0
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(etiqueta), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                stringResource(if (cerrado) R.string.permisos_solo_privilegiados else R.string.permisos_todos),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = cerrado,
                            onCheckedChange = { flags = if (it) flags or bit else flags and bit.inv() },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.permisos_nota_viejos),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onGuardar(flags); onDismiss() }) { Text(stringResource(R.string.permisos_guardar)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
