package com.savethemoney.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

// Modelos y reglas de Packages/STMCore (iOS), con los mismos nombres de columna que Supabase.

/** Errores con el mensaje en español que ve la persona (AppError de iOS). */
sealed class AppError(override val message: String) : Exception(message) {
    data object InvalidCredentials : AppError("Usuario o contraseña incorrectos.")

    /** Al cambiar la contraseña, la actual que se escribió no es la de la cuenta. */
    data object WrongCurrentPassword : AppError("La contraseña actual no es correcta.")

    /** El servidor limita los intentos seguidos (inicio de sesión, cambio de contraseña). */
    data object TooManyAttempts : AppError("Demasiados intentos seguidos. Inténtalo de nuevo más tarde.")
    data object UsernameTaken : AppError("Ese nombre de usuario ya existe. Prueba con otro.")
    data object WeakPassword : AppError("La contraseña es demasiado débil. Usa al menos ${SignUpForm.MIN_PASSWORD} caracteres.")
    data object NotSignedIn : AppError("Tu sesión ha caducado. Vuelve a iniciar sesión.")
    data object InvalidOrExpiredInvite : AppError("Ese código no es válido o ha caducado. Pide uno nuevo.")

    /** Demasiados códigos fallidos seguidos: el servidor no deja probar más hasta que pasen estos minutos. */
    data class TooManyInviteAttempts(val minutes: Int) : AppError(
        "Has probado demasiados códigos. Vuelve a intentarlo dentro de ${if (minutes == 1) "1 minuto" else "$minutes minutos"}.",
    )
    data object AlreadyMember : AppError("Ya formas parte de ese hogar.")
    data object Network : AppError("No hay conexión. Inténtalo de nuevo en un momento.")

    /** Lo escrito no vale. [campo], el del formulario que hay que corregir, si se sabe. */
    class InvalidInput(text: String, val campo: String? = null) : AppError(text)

    /**
     * Lo que se quería cambiar (un movimiento o cualquier otra fila con versión, ORC-142) ya no es lo que se leyó: otro
     * dispositivo lo cambió o lo borró antes.
     */
    data object MovementChanged : AppError(
        "Esto ha cambiado en otro dispositivo y se ha vuelto a cargar. Ciérralo, revísalo y repite el cambio si hace falta.",
    )

    /** Una persona ha dicho que ese movimiento no es de ese cargo (ORC-490). Al emparejar se prueba con otro: no se enseña. */
    data object MovementRejected : AppError("Ese movimiento no es de este pago.")
    class Unknown(val code: String) : AppError("Algo ha fallado. Inténtalo de nuevo.")
}

/**
 * Nombre de usuario. Supabase Auth necesita un email, así que cada usuario se registra con uno
 * sintético que nunca recibe correo (el dominio `.invalid` está reservado).
 */
@JvmInline
value class Username private constructor(val value: String) {
    val authEmail: String get() = "$value@$AUTH_EMAIL_DOMAIN"

    enum class Issue(val message: String) {
        TooShort("El usuario necesita al menos 3 caracteres."),
        TooLong("El usuario puede tener como mucho 30 caracteres."),
        InvalidCharacters("Usa solo letras sin tilde, números, punto, guion o guion bajo."),
        InvalidEdges("El usuario empieza y termina con una letra o un número."),
    }

    companion object {
        const val AUTH_EMAIL_DOMAIN = "savethemoney.invalid"
        private val alphanumeric = ('a'..'z').toSet() + ('0'..'9')
        private val allowed = alphanumeric + setOf('.', '_', '-')

        /**
         * Normaliza (minúsculas, sin espacios alrededor) y valida; devuelve el problema si lo hay.
         * Al crear cuenta exige letra o número al principio y al final; al iniciar sesión ([forSignIn]) no,
         * porque hay cuentas creadas antes de esa regla y el servidor las acepta.
         */
        fun parse(raw: String, forSignIn: Boolean = false): Result<Username> {
            val v = raw.trim().lowercase()
            val issue = when {
                v.length < 3 -> Issue.TooShort
                v.length > 30 -> Issue.TooLong
                !v.all { it in allowed } -> Issue.InvalidCharacters
                !forSignIn && (v.first() !in alphanumeric || v.last() !in alphanumeric) -> Issue.InvalidEdges
                else -> return Result.success(Username(v))
            }
            return Result.failure(AppError.InvalidInput(issue.message))
        }
    }
}

/** Código para unirse a un hogar, como "4K9Q2X". Lo genera el servidor. */
@JvmInline
value class InviteCode private constructor(val value: String) {
    /** Enlace que codifica el QR. */
    val link: String get() = "$SCHEME://unirse/$value"

    companion object {
        /** Sin 0/O ni 1/I/L para que no se confundan al dictarlo. */
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val LENGTH = 6
        const val SCHEME = "savethemoney"

        /** Acepta "4k9 q2x", "4K9-Q2X" o un enlace `savethemoney://unirse/4K9Q2X`. */
        fun parse(raw: String): InviteCode? {
            var text = raw.trim()
            if (text.startsWith("$SCHEME://")) text = text.substringAfterLast('/')
            val cleaned = text.uppercase().filter { !it.isWhitespace() && it != '-' }
            return if (cleaned.length == LENGTH && cleaned.all { it in ALPHABET }) InviteCode(cleaned) else null
        }
    }
}

/** Validación del formulario de crear cuenta, antes de llamar al servidor. */
data class SignUpForm(
    val username: String = "",
    val displayName: String = "",
    val password: String = "",
    val passwordConfirmation: String = "",
) {
    /** Primer problema que impide enviar el formulario, o null si está bien. */
    val firstIssue: String?
        get() = Username.parse(username).exceptionOrNull()?.message
            ?: if (password.length < MIN_PASSWORD) "La contraseña necesita al menos $MIN_PASSWORD caracteres."
            else if (password != passwordConfirmation) "Las contraseñas no coinciden."
            else null

    val trimmedDisplayName: String? get() = displayName.trim().take(60).ifEmpty { null }

    companion object { const val MIN_PASSWORD = 10 }
}

/** Formulario de cambiar la contraseña (Ajustes). La nueva sigue la misma regla que al crear la cuenta. */
data class ChangePasswordForm(
    val currentPassword: String = "",
    val newPassword: String = "",
    val newPasswordConfirmation: String = "",
) {
    /** Primer problema que impide enviar el formulario, o null si está bien. */
    val firstIssue: String?
        get() = when {
            currentPassword.isEmpty() -> "Escribe tu contraseña actual."
            newPassword.length < SignUpForm.MIN_PASSWORD -> "La contraseña necesita al menos ${SignUpForm.MIN_PASSWORD} caracteres."
            newPassword != newPasswordConfirmation -> "Las contraseñas no coinciden."
            newPassword == currentPassword -> SAME_PASSWORD
            else -> null
        }

    companion object { const val SAME_PASSWORD = "La nueva contraseña tiene que ser distinta de la actual." }
}

/** Nombre del hogar: entre 1 y 80 caracteres, sin espacios alrededor. */
fun validHouseholdName(raw: String): String? = raw.trim().takeIf { it.length in 1..80 }

@Serializable
enum class AppTheme {
    @SerialName("system") System,
    @SerialName("light") Light,
    @SerialName("dark") Dark,
}

@Serializable
data class Household(
    val id: String,
    val name: String,
    @SerialName("base_currency") val baseCurrency: String = Region.CURRENCY,
    @SerialName("month_start_day") val monthStartDay: Int = 1,
)

@Serializable
data class Profile(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String? = null,
    val theme: AppTheme = AppTheme.System,
    @SerialName("default_household_id") val defaultHouseholdId: String? = null,
) {
    /** Nombre para mostrar: el visible si lo hay, si no el de usuario. */
    val name: String get() = displayName?.takeIf { it.isNotEmpty() } ?: username
}

@Serializable
enum class MemberRole { @SerialName("owner") Owner, @SerialName("member") Member }

@Serializable
data class Membership(
    val id: String,
    @SerialName("household_id") val householdId: String,
    @SerialName("user_id") val userId: String,
    val role: MemberRole,
)

data class HouseholdMember(val profile: Profile, val role: MemberRole)

@Serializable
enum class InviteStatus { @SerialName("pending") Pending, @SerialName("accepted") Accepted, @SerialName("revoked") Revoked }

@Serializable
data class HouseholdInvite(
    val id: String,
    @SerialName("household_id") val householdId: String,
    val code: String,
    val status: InviteStatus = InviteStatus.Pending,
    /** ISO 8601, como lo devuelve Postgres. */
    @SerialName("expires_at") val expiresAt: String,
)

/**
 * Un hogar del que te han quitado (ORC-56). Tus datos de ese hogar se guardan hasta [exportUntil]
 * para que puedas exportarlos; después se borran.
 */
@Serializable
data class RemovedHousehold(
    @SerialName("household_id") val householdId: String,
    val name: String,
    /** ISO 8601, como lo devuelve Postgres. */
    @SerialName("export_until") val exportUntil: String,
) {
    /** El día en que acaba el plazo, en la zona del dispositivo; nulo si la fecha no se entiende. */
    fun exportDay(zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        runCatching { OffsetDateTime.parse(exportUntil).atZoneSameInstant(zone).toLocalDate() }.getOrNull()

    companion object {
        /** Días de plazo, los mismos que en el servidor (`private.removed_until`). */
        const val EXPORT_DAYS = 30
    }
}

/**
 * Lo que puede llevarse quien ha sido quitado de un hogar: sus movimientos, con sus cuentas y categorías
 * para poner los nombres en el CSV.
 */
@Serializable
data class RemovedHouseholdExport(
    val accounts: List<Account>,
    val categories: List<BudgetCategory>,
    val movements: List<Movement>,
)
