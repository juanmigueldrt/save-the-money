import Foundation
import Security
import STMCore

/// La clave de Anthropic en el Llavero de este dispositivo: no va a iCloud ni a otro dispositivo, y solo se lee desbloqueado.
/// Aparte de la sesión de Supabase, que guarda el SDK con sus propios ajustes.
public final class KeychainAIKeyStore: AIKeyStore {
    private let service: String

    public init(service: String = (Bundle.main.bundleIdentifier ?? "SaveTheMoney") + ".ia") { self.service = service }

    /// Lo que identifica la clave. `dataProtection`: el Llavero de iOS; en Mac pide que la app vaya firmada con un equipo.
    static func query(service: String, dataProtection: Bool) -> [CFString: Any] {
        var query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: "anthropic",
            kSecAttrSynchronizable: false
        ]
        if dataProtection { query[kSecUseDataProtectionKeychain] = true }
        return query
    }

    static func attributes(_ data: Data) -> [CFString: Any] {
        [kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
    }

    /// Con el Llavero de iOS y, si esta compilación no puede usarlo (Mac sin firmar), con el de inicio de sesión, que tampoco sale
    /// del Mac.
    private func attempt(_ operation: ([CFString: Any]) -> OSStatus) -> OSStatus {
        let status = operation(Self.query(service: service, dataProtection: true))
        guard status == errSecMissingEntitlement else { return status }
        return operation(Self.query(service: service, dataProtection: false))
    }

    public func load() -> StoredAIKey? {
        var found: CFTypeRef?
        let status = attempt { query in
            SecItemCopyMatching(query.merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 } as CFDictionary, &found)
        }
        guard status == errSecSuccess, let data = found as? Data else { return nil }
        return try? JSONDecoder().decode(StoredAIKey.self, from: data)
    }

    public func save(_ key: StoredAIKey) -> Bool {
        guard let data = try? JSONEncoder().encode(key) else { return false }
        let status = attempt { query in
            let updated = SecItemUpdate(query as CFDictionary, Self.attributes(data) as CFDictionary)
            guard updated == errSecItemNotFound else { return updated }
            return SecItemAdd(query.merging(Self.attributes(data)) { $1 } as CFDictionary, nil)
        }
        return status == errSecSuccess
    }

    public func delete() {
        _ = attempt { SecItemDelete($0 as CFDictionary) }
    }
}
