package es.secureaudit.privchat.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta oscura propia, no la de la plantilla.
//
// Oscura de base y no por seguir al sistema: esta app se usa a menudo en sitios
// donde una pantalla clara se lee desde tres asientos más allá. Desde la 1.11.2
// hay también una paleta clara, que el usuario elige en «Mi identidad»; cada
// variante es otra combinación de contrastes que hay que revisar, y aquí lo
// que no se puede leer mal es un aviso — por eso son dos y no color dinámico.

val Ink = Color(0xFF0B0E11)           // fondo
val InkElevated = Color(0xFF14181D)   // tarjetas y barras
val InkHigh = Color(0xFF1C222A)       // lo que se apoya sobre lo elevado
val Outline = Color(0xFF2B333D)       // bordes y separadores

val Mint = Color(0xFF5EE3A1)          // acento: acciones y estado verificado
val MintDeep = Color(0xFF0E3D2A)      // fondo del acento
val MintSoft = Color(0xFFB6F5D6)      // texto sobre el fondo del acento

val Alert = Color(0xFFFF6B6B)         // lo irreversible y lo que hay que mirar
val AlertContainer = Color(0xFF3A1214)

val TextPrimary = Color(0xFFE8EDF2)
val TextMuted = Color(0xFF97A3B0)     // explicaciones y estados secundarios

// Paleta clara (1.11.2). El acento sigue siendo verde y el aviso rojo, más
// oscuros para que contrasten sobre blanco: lo que un color significa
// —verificado, irreversible— no puede cambiar con el tema.
val Paper = Color(0xFFF5F7FA)          // fondo
val PaperElevated = Color(0xFFFFFFFF)  // tarjetas y barras
val PaperHigh = Color(0xFFE7ECF1)      // lo que se apoya sobre lo elevado
val OutlineLight = Color(0xFFC9D2DB)   // bordes y separadores

val MintDark = Color(0xFF0F7A52)       // acento sobre claro (≈5:1 sobre blanco)
val MintPale = Color(0xFFD3F3E3)       // fondo del acento (burbujas propias)
val MintInk = Color(0xFF0A4A31)        // texto sobre el fondo del acento

val AlertDark = Color(0xFFB3261E)
val AlertPale = Color(0xFFFCE4E2)

val TextOnPaper = Color(0xFF14181D)
val TextMutedOnPaper = Color(0xFF5B6773)
