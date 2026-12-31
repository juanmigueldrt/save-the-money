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
    fun borraTodo()
}

/**
 * La clave de Anthropic de esta persona en este dispositivo (docs/decisiones/ia-al-importar.md). Se guarda cifrada con
 * AES-GCM y una clave de Android Keystore que no sale del móvil, en unas preferencias que no van en la copia de Google
 * ni en la transferencia a otro móvil (`reglas_copia.xml`). Si no se puede descifrar (copia de otro móvil, Keystore
 * borrado), se olvida y hay que volver a ponerla: nunca se guarda en claro.
 *
 * Con la clave se guardan el día en que Anthropic la aceptó y si la persona ya ha dicho que sí a enviar las filas.
 */
class ClaveIa(private val almacen: AlmacenClave, private val clave: () -> SecretKey = ::claveKeystore) {
    /** La clave en claro, o nula si no hay o no se puede leer. */
    fun lee(): String? {
        val guardada = almacen.lee(CLAVE) ?: return null
        return try {
            descifrar(guardada)
        } catch (e: Exception) {
            borra()
            null
        }
    }

    /** Guarda [texto] (ya comprobada [dia]). false si no hay Keystore: entonces no se guarda nada. */
    fun guarda(texto: String, dia: LocalDate): Boolean {
        val cifrada = try {
            cifrar(texto)
        } catch (e: Exception) {
            return false
        }
        almacen.pon(CLAVE, cifrada)
        almacen.pon(COMPROBADA, dia.toString())
        return true
    }

    fun comprobada(): LocalDate? = almacen.lee(COMPROBADA)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** La persona ya ha aceptado que se envíen las filas. Se pregunta una vez por clave. */
    var permiso: Boolean
        get() = almacen.lee(PERMISO) == "si"
        set(valor) = almacen.pon(PERMISO, if (valor) "si" else "no")

    /** Quita la clave, el día y el permiso. Al quitarla, al cerrar sesión y al borrar la cuenta. */
    fun borra() = almacen.borraTodo()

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
    override fun borraTodo() = valores.clear()
}
