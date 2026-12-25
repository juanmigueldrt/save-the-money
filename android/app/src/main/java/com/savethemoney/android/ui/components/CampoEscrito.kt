package com.savethemoney.android.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.savethemoney.android.data.Region

/**
 * Lo escrito en un campo, con su cursor. La regla para todos: mientras se escribe, el campo se queda con lo que ha puesto el teclado,
 * letra por letra. Si se le devuelve otro texto, Compose reinicia el teclado y las letras que venían de camino se pierden (ORC-508).
 * Si el formulario lo guarda de otra manera, se dice en [comoSeGuarda], y cómo se ve lo cambia una `VisualTransformation`.
 */
@Stable
internal class CampoEscrito(valor: String, private val comoSeGuarda: (String) -> String = { it }) {
    // El cursor empieza detrás de lo que ya hay escrito.
    var campo by mutableStateOf(TextFieldValue(valor, TextRange(valor.length)))
        private set

    /** El [valor] del formulario. Solo cambia el campo si no sale de lo escrito en él: una sugerencia, una tecla de la calculadora. */
    fun recibe(valor: String) {
        if (valor != campo.text && valor != comoSeGuarda(campo.text)) campo = TextFieldValue(valor, TextRange(valor.length))
    }

    /** Lo que manda el teclado. Devuelve lo que se guarda, o nulo si solo se ha movido el cursor. */
    fun escribe(nuevo: TextFieldValue): String? {
        val cambia = nuevo.text != campo.text
        campo = nuevo
        return if (cambia) comoSeGuarda(nuevo.text) else null
    }
}

@Composable
internal fun recuerdaCampo(valor: String, comoSeGuarda: (String) -> String = { it }): CampoEscrito =
    remember { CampoEscrito(valor, comoSeGuarda) }.also { it.recibe(valor) }

/** Se ve en mayúsculas sin cambiar lo escrito. */
internal val EnMayusculas = VisualTransformation { TransformedText(AnnotatedString(mayusculasEnSuSitio(it.text)), OffsetMapping.Identity) }

/** Cada letra en su sitio, para que el cursor no se mueva: la que ocuparía más («ß» es «SS») se queda como está. */
internal fun mayusculasEnSuSitio(texto: String): String = buildString {
    texto.forEach { letra -> append(letra.toString().uppercase(Region.locale).singleOrNull() ?: letra) }
}
