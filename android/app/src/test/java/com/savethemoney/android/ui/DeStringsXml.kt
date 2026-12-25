package com.savethemoney.android.ui

import com.savethemoney.android.R
import java.io.File

/** Los textos de `strings.xml` para las pruebas, que no tienen Android. Gradle las corre desde `android/app`. */
internal object DeStringsXml : TextosComparar.Frases {
    private val xml = File("src/main/res/values/strings.xml").readText().replace("\\u00A0", "\u00A0")
    private val nombres = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private val plurales = R.plurals::class.java.fields.associate { it.getInt(null) to it.name }

    override fun texto(id: Int, vararg datos: Any) =
        xml.substringAfter("<string name=\"${nombres.getValue(id)}\">").substringBefore("</string>").format(*datos)

    override fun plural(id: Int, cuantos: Int) =
        xml.substringAfter("<plurals name=\"${plurales.getValue(id)}\">").substringBefore("</plurals>")
            .substringAfter("quantity=\"${if (cuantos == 1) "one" else "other"}\">").substringBefore("</item>").format(cuantos)
}
