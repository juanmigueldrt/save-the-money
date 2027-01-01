package com.savethemoney.android.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.savethemoney.android.R
import com.savethemoney.android.data.Dolares

/** Los textos por su id: los de la app en la pantalla y los de `strings.xml` en las pruebas, que no tienen Android. */
internal interface TextosIa {
    fun texto(id: Int, datos: List<Any>): String

    fun plural(id: Int, cuantos: Int, datos: List<Any>): String
}

@Composable
internal fun textosIa(): TextosIa {
    val r = LocalResources.current
    return object : TextosIa {
        override fun texto(id: Int, datos: List<Any>) = r.getString(id, *datos.toTypedArray())

        override fun plural(id: Int, cuantos: Int, datos: List<Any>) = r.getQuantityString(id, cuantos, *datos.toTypedArray())
    }
}

/**
 * Lo que lee el lector de pantalla en Ajustes › IA, en «Quién puede usar mi clave» y en los avisos del límite al importar:
 * cada importe con su unidad en palabras («8,80 dólares»), nunca con «$» ni suelto. Solo «de 20» va sin unidad, justo
 * detrás de otro importe en dólares, como en el diseño.
 */
internal object LeidoIa {
    /** «Tu gasto en diciembre: 8,80 dólares de 20. Te quedan 11,20 dólares. Se renueva el 1 de enero.» */
    fun tuGasto(t: TextosIa, mes: String, gastado: Long, tope: Long, queda: Long, renueva: String) = t.texto(
        R.string.ia_tu_gasto_leido,
        listOf(mes, Dolares.leido(gastado), Dolares.numero(tope, sinCentimosSiEnteros = true), Dolares.leido(queda), renueva),
    )

    /** En la hoja de una persona, que ve el dueño: «Gasto en diciembre: 8,80 dólares de 20. Le quedan 11,20 dólares…». */
    fun suGasto(t: TextosIa, mes: String, gastado: Long, tope: Long, queda: Long, renueva: String) = t.texto(
        R.string.ia_su_gasto_leido,
        listOf(mes, Dolares.leido(gastado), Dolares.numero(tope, sinCentimosSiEnteros = true), Dolares.leido(queda), renueva),
    )

    /** «Gasto en diciembre: 31,40 dólares de 100. Quedan 68,60 dólares entre todos. Se renueva el 1 de enero.» */
    fun gastoTotal(t: TextosIa, mes: String, gastado: Long, tope: Long, queda: Long, renueva: String, conOtras: Boolean): String {
        val pie = t.texto(if (conOtras) R.string.ia_quedan_entre_todos else R.string.ia_quedan, listOf(Dolares.leido(queda), renueva))
        return t.texto(R.string.ia_gasto_total_leido, listOf(mes, Dolares.leido(gastado), Dolares.numero(tope, sinCentimosSiEnteros = true), pie))
    }

    /** Una persona de la lista: «ivan. 8,80 dólares gastados, límite de 20 dólares.» */
    fun persona(t: TextosIa, nombre: String, gastado: Long, tope: Long?, enSuLimite: Boolean): String = when {
        tope == null -> t.texto(R.string.ia_persona_sin_limite_leida, listOf(nombre, Dolares.leido(gastado)))
        enSuLimite -> t.texto(R.string.ia_persona_en_su_limite_leida, listOf(nombre, Dolares.leido(tope, sinCentimosSiEnteros = true)))
        else -> t.texto(R.string.ia_persona_leida, listOf(nombre, Dolares.leido(gastado), Dolares.leido(tope, sinCentimosSiEnteros = true)))
    }

    /** La fila de «Quién puede usar mi clave»: «2 personas y tú · 31,40 dólares en diciembre». */
    fun resumenPanel(t: TextosIa, otras: Int, gastado: Long, mes: String): String {
        val gasto = Dolares.leido(gastado)
        return if (otras == 0) t.texto(R.string.ia_solo_tu_gasto, listOf(gasto, mes)) else t.plural(R.plurals.ia_personas_y_tu, otras, listOf(otras, gasto, mes))
    }

    /** «Te quedan 0,03 dólares y esta petición puede costar más. Se renueva el 1 de enero.» */
    fun quedaPoco(t: TextosIa, queda: Long, renueva: String) = t.texto(R.string.ia_queda_poco, listOf(Dolares.leido(queda), renueva))

    /** «Has llegado a tu límite de este mes. Son 20 dólares y se renueva el 1 de enero. Mientras, sigue a mano.» */
    fun limitePersona(t: TextosIa, tope: Long, renueva: String): String {
        val detalle = t.texto(R.string.ia_limite_persona_detalle, listOf(Dolares.leido(tope, sinCentimosSiEnteros = true), renueva))
        return "${t.texto(R.string.ia_limite_persona, emptyList())}. $detalle"
    }
}
