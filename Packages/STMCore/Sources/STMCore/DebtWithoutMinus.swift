import Foundation

/// Lo que se debe en una tarjeta o un préstamo va en negativo. Escrito sin el menos cuenta como dinero a favor: la app lo avisa y
/// deja guardar igual (ORC-502). Como `DebtWithoutMinus.kt` en Android; los casos están en `testdata/vectors/debt_without_minus.json`.
public enum DebtWithoutMinus {
    /// Lo que quedaría a favor con `text` escrito en una cuenta de tipo `kind`, o nil si no hay nada que avisar.
    public static func inFavor(kind: AccountKind, text: String, currency: String = AppRegion.currency) -> Money? {
        guard kind.isLiability, let money = Money(entered: text, currency: currency), money.minor > 0 else { return nil }
        return money
    }

    /// `inFavor` con el menos delante, para dejarlo en el campo: «−1.900,00». `Money(entered:)` lo lee tal cual.
    public static func withMinus(_ inFavor: Money) -> String {
        (-inFavor).written(options: .standard).withoutSymbol.text.trimmingCharacters(in: .whitespaces)
    }
}
