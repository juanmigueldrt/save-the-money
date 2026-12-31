package com.savethemoney.android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.time.LocalDate
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Dónde se guardan los textos de [ClaveIa]: unas preferencias propias en la app y un mapa en las pruebas. */
interface AlmacenClave {
    fun lee(nombre: String): String?
    fun pon(nombre: String, valor: String)
    fun quita(nombre: String)
    fun borraTodo()
}

/**
 * La clave de Anthropic de esta persona en este dispositivo (docs/decisiones/ia-al-importar.md). Se guarda cifrada con
 * AES-GCM y una clave de Android Keystore que no sale del móvil, en unas preferencias que no van en la copia de Google
 * ni en la transferencia a otro móvil (`reglas_copia.xml`). Si no se puede descifrar (copia de otro móvil, Keystore
 * borrado), se olvida y hay que volver a ponerla: nunca se guarda en claro.
 *
 * Con la clave se guardan el día en que Anthropic la aceptó y si la persona ya ha dicho que sí a enviar las filas.
 *
 * Todo va con el id de la [cuenta] (ORC-550): si el servidor rechaza la sesión y entra otra cuenta en el móvil, no ve
 * la clave ni el permiso de la anterior; si vuelve la misma, los conserva. Sin cuenta no hay clave.
 */
class ClaveIa(private val almacen: AlmacenClave, private val clave: () -> SecretKey = ::claveKeystore) {
    /** La cuenta con sesión. La pone [com.savethemoney.android.ui.IaModel]. */
    var cuenta: String? = null

    private fun conCuenta(nombre: String): String? = cuenta?.let { "$nombre.$it" }

    /** La clave en claro, o nula si no hay o no se puede leer. */
    fun lee(): String? {
        val guardada = conCuenta(CLAVE)?.let(almacen::lee) ?: return null
        return try {
            descifrar(guardada)
        } catch (e: Exception) {
            borra()
            null
        }
    }

    /** Guarda [texto] (ya comprobada [dia]). false si no hay Keystore o no hay cuenta: entonces no se guarda nada. */
    fun guarda(texto: String, dia: LocalDate): Boolean {
        val nombre = conCuenta(CLAVE) ?: return false
        val cifrada = try {
            cifrar(texto)
        } catch (e: Exception) {
            return false
        }
        almacen.pon(nombre, cifrada)
        almacen.pon(conCuenta(COMPROBADA)!!, dia.toString())
        return true
    }

    fun comprobada(): LocalDate? = conCuenta(COMPROBADA)?.let(almacen::lee)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** La persona ya ha aceptado que se envíen las filas. Se pregunta una vez por clave. */
    var permiso: Boolean
        get() = conCuenta(PERMISO)?.let(almacen::lee) == "si"
        set(valor) {
            conCuenta(PERMISO)?.let { almacen.pon(it, if (valor) "si" else "no") }
        }

    /** Quita la clave, el día y el permiso de esta cuenta. Al quitarla. */
    fun borra() {
        listOf(CLAVE, COMPROBADA, PERMISO).forEach { n -> conCuenta(n)?.let(almacen::quita) }
    }

    /** Quita las de todas las cuentas. Al cerrar sesión y al borrar la cuenta. */
    fun borraTodas() = almacen.borraTodo()

    /** Hay una clave guardada antes de ORC-550, sin cuenta. */
    val sinDueno get() = almacen.lee(CLAVE) != null

    /**
     * La clave de antes de ORC-550 (sin cuenta) pasa a ser de [dueno], con su día y su permiso. Sin dueño (no se puede saber
     * de quién es), se borra.
     */
    fun asigna(dueno: String?) {
        val antes = listOf(CLAVE, COMPROBADA, PERMISO).associateWith { almacen.lee(it) }
        if (dueno != null) antes.forEach { (n, v) -> if (v != null) almacen.pon("$n.$dueno", v) }
        antes.keys.forEach(almacen::quita)
    }

    // Formato guardado: Base64(IV de 12 bytes + texto cifrado con la etiqueta GCM), como SesionCifrada.
    private fun cifrar(texto: String): String {
        val cipher = Cipher.getInstance(TRANSFORMACION)
        cipher.init(Cipher.ENCRYPT_MODE, clave())
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(texto.toByteArray(Charsets.UTF_8)))
    }

    private fun descifrar(guardada: String): String {
        val bytes = Base64.getDecoder().decode(guardada)
        val cipher = Cipher.getInstance(TRANSFORMACION)
        cipher.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, bytes, 0, IV))
        return String(cipher.doFinal(bytes, IV, bytes.size - IV), Charsets.UTF_8)
    }

    companion object {
        /** El archivo de preferencias. `reglas_copia.xml` y `reglas_copia_antiguas.xml` lo dejan fuera de las copias. */
        const val ARCHIVO = "clave_ia"
        private const val CLAVE = "clave"
        private const val COMPROBADA = "comprobada"
        private const val PERMISO = "permiso"
        private const val ALIAS = "clave-anthropic"
        private const val TRANSFORMACION = "AES/GCM/NoPadding"
        private const val IV = 12

        fun de(context: Context): ClaveIa = ClaveIa(almacen(context, ARCHIVO))

        /** Unas preferencias propias como [AlmacenClave]. */
        fun almacen(context: Context, archivo: String): AlmacenClave {
            val prefs = context.getSharedPreferences(archivo, Context.MODE_PRIVATE)
            return object : AlmacenClave {
                override fun lee(nombre: String) = prefs.getString(nombre, null)
                override fun pon(nombre: String, valor: String) {
                    prefs.edit { putString(nombre, valor) }
                }
                override fun quita(nombre: String) {
                    prefs.edit { remove(nombre) }
                }
                override fun borraTodo() {
                    prefs.edit { clear() }
                }
            }
        }

        private fun claveKeystore(): SecretKey {
            val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (almacen.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generador.init(
                KeyGenParameterSpec
                    .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generador.generateKey()
        }
    }
}

/** Almacén en memoria: modo demo y pruebas. */
class AlmacenEnMemoria : AlmacenClave {
    val valores = mutableMapOf<String, String>()
    override fun lee(nombre: String) = valores[nombre]
    override fun pon(nombre: String, valor: String) {
        valores[nombre] = valor
    }
    override fun quita(nombre: String) {
        valores.remove(nombre)
    }
    override fun borraTodo() = valores.clear()
}
