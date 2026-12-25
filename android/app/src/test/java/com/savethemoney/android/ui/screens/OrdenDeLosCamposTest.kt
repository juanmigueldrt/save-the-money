package com.savethemoney.android.ui.screens

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.ExtraBudget
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RecurringSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Con varios campos mal, se avisa del primero que se ve: el orden de las comprobaciones es el de la pantalla. */
class OrdenDeLosCamposTest {
    private fun comprueba(pantalla: String) = Regex("""noVale\((?:it|[^\n]*?\)), "(\w+)"\)""")
        .findAll(File("src/main/java/com/savethemoney/android/ui/screens/Pantalla$pantalla.kt").readText())
        .map { it.groupValues[1] }.distinct().toList()

    @Test
    fun losFormulariosCompruebanEnElOrdenDeLaPantalla() {
        assertEquals(listOf("importe", "concepto", "cuenta", "destino"), comprueba("07"))
        assertEquals(listOf("nombre", "saldo"), comprueba("09"))
        assertEquals(listOf("nombre", "importe", "oferta"), comprueba("21"))
        assertEquals(listOf("nombre", "objetivo", "inicio", "previsto"), comprueba("24"))
        assertEquals(listOf("nombre", "precio", "comision"), comprueba("39"))
        assertEquals(listOf("nombre", "limite"), comprueba("45"))
    }

    /** Lo que se comprueba antes de leer los demás campos solo puede fallar por el nombre: si no, el aviso saldría en otro sitio. */
    @Test
    fun loPrimeroSoloMiraElNombre() {
        val dia = LocalDate.of(2026, 1, 31)
        val comprobaciones = listOf<(String) -> String?>(
            { AccountDraft(it, AccountKind.Checking).issue },
            { RecurringSeries("", "", it, amountMinor = 1, startsOn = dia.toString()).issue },
            { Goal("", "", it, targetMinor = 1).issue },
            { Holding("", "", it).issue },
            { ExtraBudget("", "", it, limit = 1, startsOn = dia).issue },
            { MovementDraft("", null, dia, 1, it).issue },
        )
        comprobaciones.forEach { issue ->
            assertNotNull(issue(" "))
            assertNull(issue("Luz"))
        }
    }
}
