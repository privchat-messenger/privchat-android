package es.secureaudit.privchat.chat

import es.secureaudit.p2pmsg.assertTrue

private const val HUELLA = "0123456789ABCDEF0123456789ABCDEF01234567"

fun test_puentes_linea_directa_se_reconoce() {
    val c = Puentes.clasifica("203.0.113.7:9001 $HUELLA")
    assertTrue(c.directos == 1, "debia ver 1 directo, vio ${c.directos}")
    assertTrue(c.transportes.isEmpty(), "no habia transportes")
    assertTrue(c.invalidos == 0, "no habia invalidos")
}

/** Lo que la gente copia de verdad del sitio de Tor lleva el prefijo. */
fun test_puentes_admite_el_prefijo_bridge() {
    assertTrue(Puentes.clasifica("Bridge 203.0.113.7:9001 $HUELLA").directos == 1, "con prefijo")
    assertTrue(Puentes.clasifica("bridge 203.0.113.7:9001 $HUELLA").directos == 1, "en minuscula")
}

/**
 * Lo que bridges.torproject.org entrega por defecto es obfs4, asi que este es el
 * caso mas comun. Con lyrebird empaquetado **cuenta como utilizable**.
 */
fun test_puentes_acepta_obfs4_y_snowflake() {
    val c = Puentes.clasifica(
        "obfs4 203.0.113.7:9001 $HUELLA cert=abcdef iat-mode=0\n" +
            "snowflake 192.0.2.3:80 $HUELLA fingerprint=xyz",
    )
    assertTrue(
        c.transportes == listOf("obfs4", "snowflake"),
        "debia nombrar los transportes, dijo ${c.transportes}",
    )
    assertTrue(c.utilizables == 2, "los dos sirven, conto ${c.utilizables}")
}

/** Lo que lyrebird no trae tiene que separarse de lo que si. */
fun test_puentes_separa_los_transportes_que_no_hay() {
    val c = Puentes.clasifica(
        "obfs3 203.0.113.7:9001 $HUELLA\n" +
            "webtunnel 192.0.2.3:443 $HUELLA url=https://ejemplo",
    )
    assertTrue(c.transportes == listOf("webtunnel"), "solo webtunnel vale, dijo ${c.transportes}")
    assertTrue(c.noSoportados == listOf("obfs3"), "debia nombrar obfs3, dijo ${c.noSoportados}")
}

fun test_puentes_mezcla_se_separa_bien() {
    val c = Puentes.clasifica(
        "# mis puentes\n" +
            "203.0.113.7:9001 $HUELLA\n" +
            "obfs4 198.51.100.2:443 $HUELLA cert=x\n" +
            "\n" +
            "basura\n" +
            "[2001:db8::1]:9001 $HUELLA",
    )
    assertTrue(c.directos == 2, "dos directos, uno IPv6; vio ${c.directos}")
    assertTrue(c.transportes == listOf("obfs4"), "un transporte; dijo ${c.transportes}")
    assertTrue(c.invalidos == 1, "solo 'basura' es invalida; vio ${c.invalidos}")
    assertTrue(c.utilizables == 3, "dos directos mas un obfs4; conto ${c.utilizables}")
}

/** Los comentarios y las lineas vacias no cuentan para nada. */
fun test_puentes_ignora_comentarios_y_vacias() {
    val c = Puentes.clasifica("\n\n# nada\n   \n")
    assertTrue(
        c.directos == 0 && c.transportes.isEmpty() && c.invalidos == 0,
        "todo vacio, pero salio $c",
    )
}

/**
 * Cuatro obfs4 son cuatro puentes, no uno. `utilizables` contaba nombres de
 * transporte unicos en vez de lineas, y el usuario con cuatro puentes veia
 * «1 puente utilizable» (fallo 16, primera mitad).
 */
fun test_puentes_varios_del_mismo_transporte_cuentan_todos() {
    val c = Puentes.clasifica(
        (1..4).joinToString("\n") { "obfs4 203.0.113.$it:443 $HUELLA cert=x iat-mode=0" },
    )
    assertTrue(c.conTransporte == 4, "cuatro lineas obfs4, conto ${c.conTransporte}")
    assertTrue(c.utilizables == 4, "cuatro utilizables, conto ${c.utilizables}")
    assertTrue(c.transportes == listOf("obfs4"), "un solo nombre, dijo ${c.transportes}")
}

/**
 * Puentes pegados en una sola linea —lo que pasa al copiar de un correo o de
 * la web de Tor— tienen que reconocerse igual (fallo 16, segunda mitad).
 */
fun test_puentes_pegados_en_una_linea_se_separan() {
    val pegado = "obfs4 203.0.113.7:443 $HUELLA cert=abc iat-mode=0 " +
        "obfs4 198.51.100.2:443 $HUELLA cert=xyz iat-mode=0 " +
        "203.0.113.9:9001 $HUELLA " +
        "Bridge 203.0.113.10:9001 $HUELLA"
    val normalizado = Puentes.normaliza(pegado)
    assertTrue(
        normalizado.lines().size == 4,
        "cuatro puentes, salieron ${normalizado.lines().size}: $normalizado",
    )
    val c = Puentes.clasifica(pegado)
    assertTrue(c.conTransporte == 2, "dos obfs4, conto ${c.conTransporte}")
    assertTrue(c.directos == 2, "dos directos, conto ${c.directos}")
    assertTrue(c.utilizables == 4, "cuatro utilizables, conto ${c.utilizables}")
    assertTrue(c.invalidos == 0, "nada invalido, conto ${c.invalidos}")
}

/**
 * Los parametros clave=valor llevan cosas con pinta de puerto dentro
 * (url=https://x:443, ice=stun:...:19302): no pueden partir la linea.
 */
fun test_puentes_normaliza_no_parte_parametros_con_puerto() {
    val webtunnel = "webtunnel [2001:db8::1]:443 $HUELLA url=https://ejemplo.com:443/x ver=0.0.1"
    val snowflake = "snowflake 192.0.2.3:80 $HUELLA " +
        "ice=stun:stun.l.google.com:19302,stun:stun.antisip.com:3478 utls-imitate=hellorandomizedalpn"
    for (linea in listOf(webtunnel, snowflake)) {
        assertTrue(
            Puentes.normaliza(linea) == linea,
            "una linea sola tiene que salir intacta: ${Puentes.normaliza(linea)}",
        )
    }
}

/** Sobre texto ya bien partido, normalizar es la identidad (menos el recorte). */
fun test_puentes_normaliza_es_identidad_sobre_texto_limpio() {
    val limpio = "# comentario\n" +
        "203.0.113.7:9001 $HUELLA\n" +
        "obfs4 198.51.100.2:443 $HUELLA cert=x iat-mode=0"
    assertTrue(
        Puentes.normaliza(limpio) == limpio,
        "cambio un texto que ya estaba bien: ${Puentes.normaliza(limpio)}",
    )
}
