import Foundation

extension InMemoryBackend: ColorPairService {
    public func colorPair() async throws -> StoredColorPair {
        let user = try requireUser()
        return .value(colorPairs[user] ?? ColorPair.original.rawValue)
    }

    /// Como la restricción de la columna: solo `original` y `chicle`.
    public func setColorPair(_ key: String) async throws {
        let user = try requireUser()
        guard ColorPair(rawValue: key) != nil else { throw AppError.invalidInput("color_pair") }
        colorPairs[user] = key
    }
}
