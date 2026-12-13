package es.secureaudit.privchat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import es.secureaudit.privchat.apariencia.Acento
import es.secureaudit.privchat.apariencia.Apariencia
import es.secureaudit.privchat.apariencia.PaletaApariencia
import es.secureaudit.privchat.apariencia.Tema
import es.secureaudit.privchat.chat.Preferences

/**
 * Dos esquemas propios —oscuro y, desde la 1.11.2, claro— y ninguno dinámico.
 *
 * Sin color dinámico, que es lo que traía la plantilla: toma la paleta del
 * fondo de pantalla del usuario, y eso aquí es un problema concreto: el verde
 * del acento y el rojo de los avisos dejarían de ser el verde y el rojo de
 * siempre para pasar a ser dos tonos de lo que sea que tenga puesto. En una
 * app donde un color distingue "verificado" de "nadie ha comprobado esto",
 * esa no es una decisión del sistema.
 *
 * El oscuro sigue siendo el de por defecto (ver [Preferences.tema]); el claro
 * existe porque lo tienen todas las mensajerías y hay quien no lee bien sobre
 * oscuro. En los dos, el verde y el rojo significan lo mismo.
 */
private val PrivChatColors = darkColorScheme(
    primary = Mint,
    onPrimary = Ink,
    primaryContainer = MintDeep,
    onPrimaryContainer = MintSoft,
    secondary = MintSoft,
    onSecondary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = Ink,
    onSurface = TextPrimary,
    surfaceVariant = InkHigh,
    onSurfaceVariant = TextMuted,
    error = Alert,
    onError = Ink,
    errorContainer = AlertContainer,
    onErrorContainer = Alert,
    outline = Outline,
    outlineVariant = Outline,
    surfaceContainer = InkElevated,
    surfaceContainerHigh = InkHigh,
    surfaceContainerHighest = InkHigh,
)

private val PrivChatColorsClaro = lightColorScheme(
    primary = MintDark,
    onPrimary = PaperElevated,
    primaryContainer = MintPale,
    onPrimaryContainer = MintInk,
    secondary = MintDark,
    onSecondary = PaperElevated,
    background = Paper,
    onBackground = TextOnPaper,
    surface = Paper,
    onSurface = TextOnPaper,
    surfaceVariant = PaperHigh,
    onSurfaceVariant = TextMutedOnPaper,
    error = AlertDark,
    onError = PaperElevated,
    errorContainer = AlertPale,
    onErrorContainer = AlertDark,
    outline = OutlineLight,
    outlineVariant = OutlineLight,
    surfaceContainer = PaperElevated,
    surfaceContainerHigh = PaperHigh,
    surfaceContainerHighest = PaperHigh,
)

/**
 * «Negro» (fase 3 de docs/diseno-apariencia.md, §5): el oscuro con el fondo a
 * `#000000` y las tarjetas un escalón por encima. El verde y el rojo son los
 * del oscuro, exactos.
 */
private val PrivChatColorsNegro = PrivChatColors.copy(
    background = Color(PaletaApariencia.NEGRO_FONDO),
    surface = Color(PaletaApariencia.NEGRO_FONDO),
    surfaceContainer = Color(PaletaApariencia.NEGRO_ELEVADO),
)

/**
 * El color de la app elegido (O4): el `primary` y su familia salen del
 * [Acento]; el resto del esquema no cambia. Con VERDE, los de siempre exactos.
 */
private fun ColorScheme.conAcento(a: Acento, oscuro: Boolean): ColorScheme = copy(
    primary = Color(a.color(oscuro)),
    onPrimary = Color(a.sobre(oscuro)),
    primaryContainer = Color(a.contenedor(oscuro)),
    onPrimaryContainer = Color(a.sobreContenedor(oscuro)),
    secondary = Color(if (oscuro) a.sobreContenedorOscuro else a.claro),
)

/**
 * El color de lo que **significa** algo (O4): verificado en persona,
 * entregado, conectado, cifrado. Desde el 14-11 (el usuario, viéndolo en las
 * cinco plataformas) sigue el color de la app; se mantiene aparte para poder
 * separarlo otra vez sin volver a clasificar los 55 sitios.
 */
val LocalVerificado = staticCompositionLocalOf { Color(PaletaApariencia.VERIFICADO_OSCURO) }

/** Atajo de [LocalVerificado], para escribir `colorVerificado` donde antes ponía `colorScheme.primary`. */
val colorVerificado: Color
    @Composable get() = LocalVerificado.current

/** El fondo suave de «verificado» y su texto (la banda de «el código coincide»), también fijos. */
val LocalVerificadoContenedor = staticCompositionLocalOf { Color(Acento.VERDE.contenedorOscuro) to Color(Acento.VERDE.sobreContenedorOscuro) }

val colorVerificadoContenedor: Color
    @Composable get() = LocalVerificadoContenedor.current.first

val colorSobreVerificadoContenedor: Color
    @Composable get() = LocalVerificadoContenedor.current.second

/**
 * La apariencia vigente (Ajustes → Apariencia), para quien la necesite debajo
 * de la raíz: las burbujas, la lista, los fondos. Por defecto, la de siempre.
 */
val LocalApariencia = staticCompositionLocalOf { Apariencia() }

/** Cambiar la apariencia desde Ajustes: lo pone la raíz, que es quien la guarda. */
val LocalCambiarApariencia = staticCompositionLocalOf<(Apariencia) -> Unit> { {} }

/** La densidad del aparato sin la escala de letra de Apariencia (la usa [SinApariencia]). */
private val LocalDensidadSistema = staticCompositionLocalOf<Density?> { null }

/** true si con esta preferencia toca pintar oscuro. "sistema" sigue al ajuste del teléfono. */
@Composable
fun temaOscuro(tema: String): Boolean = when (Tema.de(tema)) {
    Tema.CLARO -> false
    Tema.SISTEMA -> isSystemInDarkTheme()
    Tema.OSCURO, Tema.NEGRO -> true
}

/**
 * El tema de la app. [apariencia] trae el resto de Ajustes → Apariencia: la
 * escala de letra multiplica la del sistema (no la sustituye) y lo demás lo
 * leen las pantallas de [LocalApariencia]. El tema manda [tema].
 */
@Composable
fun PrivChatTheme(
    tema: String = Preferences.TEMA_SISTEMA,
    apariencia: Apariencia = Apariencia(tema = Tema.de(tema)),
    content: @Composable () -> Unit,
) {
    val oscuro = temaOscuro(tema)
    val esquema = when {
        Tema.de(tema) == Tema.NEGRO -> PrivChatColorsNegro
        oscuro -> PrivChatColors
        else -> PrivChatColorsClaro
    }.conAcento(apariencia.acento, oscuro)
    val sistema = LocalDensity.current
    val conLetra = if (apariencia.letra == 100) sistema else Density(sistema.density, sistema.fontScale * apariencia.escalaLetra)
    CompositionLocalProvider(
        LocalApariencia provides apariencia,
        // Decisión del usuario (14-11, viéndolo): verificado, entregado y conectado
        // también llevan el color de la app.
        LocalVerificado provides Color(apariencia.acento.color(oscuro)),
        LocalVerificadoContenedor provides (Color(apariencia.acento.contenedor(oscuro)) to Color(apariencia.acento.sobreContenedor(oscuro))),
        LocalDensidadSistema provides sistema,
        LocalDensity provides conLetra,
    ) {
        MaterialTheme(
            colorScheme = esquema,
            typography = Typography,
            content = content,
        )
    }
}

/**
 * Lo que no hereda nada de Apariencia: el disfraz de calculadora (§5). Letra
 * del sistema, medidas de siempre y, con «Negro», el oscuro de siempre: una
 * calculadora que cambiara con los ajustes de PrivChat dejaría de parecer
 * una calculadora cualquiera.
 */
@Composable
fun SinApariencia(content: @Composable () -> Unit) {
    val sistema = LocalDensidadSistema.current ?: LocalDensity.current
    val oscuro = MaterialTheme.colorScheme.background != PrivChatColorsClaro.background
    CompositionLocalProvider(LocalApariencia provides Apariencia(), LocalDensity provides sistema) {
        MaterialTheme(
            colorScheme = if (oscuro) PrivChatColors else PrivChatColorsClaro,
            typography = Typography,
            content = content,
        )
    }
}
