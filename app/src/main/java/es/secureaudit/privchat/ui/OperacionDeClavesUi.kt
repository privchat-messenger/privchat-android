package es.secureaudit.privchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import es.secureaudit.p2pmsg.storage.OperacionDeClaves
import es.secureaudit.privchat.R
import kotlinx.coroutines.launch

/**
 * Mientras hay una operación de claves en marcha (poner o quitar el PIN, el
 * de pánico, una mudanza…), «atrás» no hace nada y lo dice con una línea
 * (fallo 124, §1.5.c del diagnóstico). Salir de la app no interrumpe nada:
 * la operación corre en IO; pero quien pulsa atrás porque «no pasa nada» es
 * justo la persona impaciente del fallo, y esta línea es lo que le faltó.
 *
 * Fuera de `ReadyApp` a propósito: ese método no puede crecer.
 */
@Composable
fun BloqueoAtrasDuranteClaves(snackbar: SnackbarHostState) {
    val enCurso by OperacionDeClaves.estado.collectAsState()
    val texto = stringResource(R.string.claves_espera_atras)
    val scope = rememberCoroutineScope()
    val cambiandoPin = enCurso?.tipo == OperacionDeClaves.Tipo.PONER_PIN || enCurso?.tipo == OperacionDeClaves.Tipo.QUITAR_PIN
    BackHandler(enabled = cambiandoPin) {
        scope.launch { snackbar.showSnackbar(texto) }
    }
}
