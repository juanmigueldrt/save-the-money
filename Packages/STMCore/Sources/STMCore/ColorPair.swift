import Foundation

/// La pareja de colores que elige cada persona (ORC-529). Solo cambia el color principal y el de apoyo; ingresos, gastos,
/// avisos, el logotipo y el icono no cambian. Se guarda en su cuenta, en `profiles.color_pair`.
public enum ColorPair: String, CaseIterable, Sendable {
    /// Azul y lima, la de serie.
    case original
    /// Rosa y amarillo.
    case chicle

    /// La de esa clave de `profiles.color_pair`. Una que no se conoce, o ninguna, es «Original»: la app nunca falla por eso.
    public init(storedKey: String?) {
        self = storedKey.flatMap(ColorPair.init(rawValue:)) ?? .original
    }

    public var title: String {
        switch self {
        case .original: localized("Original")
        case .chicle: localized("Chicle")
        }
    }

    /// Sus dos colores, en palabras: el color nunca es la única pista.
    public var detail: String {
        switch self {
        case .original: localized("Azul y lima")
        case .chicle: localized("Rosa y amarillo")
        }
    }
}

/// Lo que dice la cuenta de su pareja de colores.
public enum StoredColorPair: Equatable, Sendable {
    /// `profiles.color_pair` tal cual; uno que no se conoce cuenta como «original» (`ColorPair(storedKey:)`).
    case value(String?)
    /// La base aún no tiene la columna: la app sigue con «original» y no falla.
    case missingColumn
}

/// La pareja de colores de la cuenta. Va aparte del perfil: pedir una columna que no existe hace fallar la lectura entera,
/// y el perfil tiene que cargarse aunque la base aún no la tenga.
public protocol ColorPairService: Sendable {
    /// Lanza `AppError.network` sin red y otro `AppError` si falla otra cosa.
    func colorPair() async throws -> StoredColorPair
    /// Cambia solo esa columna de la fila propia. Lanza `AppError.network` sin red y otro `AppError` si el servidor no lo acepta.
    func setColorPair(_ key: String) async throws
}

/// La base todavía no tiene `color_pair`: al leer, Postgres da `42703`; al escribir, PostgREST no la encuentra en su caché
/// y da `PGRST204`.
public let missingColumnCodes: Set<String> = ["42703", "PGRST204"]

public extension AppError {
    /// El servidor no va a aceptar nunca ese cambio de colores: un valor que no admite, una base sin la columna o sin permiso
    /// para cambiarla. Repetirlo no sirve. Lo demás (sin red, un fallo pasajero, la sesión caducada) puede salir bien más tarde.
    var isPermanentRejection: Bool {
        switch self {
        case .invalidInput: true
        case .unknown(let code): missingColumnCodes.contains(code) || code == "42501"
        default: false
        }
    }
}
