import Foundation
import STMCore
import Supabase

/// La pareja de colores de la cuenta, en `profiles.color_pair` (ORC-529). Se lee y se escribe aparte del perfil.
extension SupabaseBackend: ColorPairService {
    private struct ColorPairRow: Codable, Sendable {
        var colorPair: String?
        enum CodingKeys: String, CodingKey { case colorPair = "color_pair" }
    }

    public func colorPair() async throws -> StoredColorPair {
        let id = try await userId()
        do {
            // Fuera de `mapped`: una base sin la columna no es un fallo y saldría en el registro en cada carga.
            let row: ColorPairRow = try await client.from("profiles").select("color_pair").eq("id", value: id.uuidString)
                .single().execute().value
            return .value(row.colorPair)
        } catch where Self.isMissingColumn(error) {
            return .missingColumn
        } catch {
            return try await mapped { throw error }
        }
    }

    public func setColorPair(_ key: String) async throws {
        let id = try await userId()
        try await mapped {
            try await client.from("profiles").update(ColorPairRow(colorPair: key)).eq("id", value: id.uuidString).execute()
        }
    }

    /// La base aún no tiene `color_pair` (`missingColumnCodes`).
    static func isMissingColumn(_ error: Error) -> Bool {
        guard let error = error as? PostgrestError, let code = error.code else { return false }
        return missingColumnCodes.contains(code)
    }
}
