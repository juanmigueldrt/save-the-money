import SwiftUI
import STMCore
import STMUI

/// Campo de importe que también hace cuentas: "12,50+3×2".
/// En iPhone añade + − × ÷ encima del teclado numérico (que no los trae; con `showsKeysBelow`, debajo del campo) y,
/// si hay una operación, enseña el resultado debajo.
struct AmountField: View {
    let title: String
    @Binding var text: String
    let prompt: Text?
    /// En una hoja con el botón de guardar al pie, la barra del teclado lo taparía al salir por primera vez.
    let showsKeysBelow: Bool
    /// Un botón que va en la barra del teclado en lugar de + − × ÷, como «Ponerle el menos» cuando su aviso no cabe.
    let replacingKeys: (title: String, action: () -> Void)?
    /// Cada vez que cambia, VoiceOver vuelve al campo: tras «Ponerle el menos», que quita el aviso donde estaba (ORC-502).
    let voiceOverReturn: Int

    @FocusState private var focused: Bool
    @AccessibilityFocusState private var voiceOverFocused: Bool
    @Environment(\.textStyle) private var style

    init(_ title: String, text: Binding<String>, prompt: Text? = nil, showsKeysBelow: Bool = false,
         replacingKeys: (title: String, action: () -> Void)? = nil, voiceOverReturn: Int = 0) {
        self.title = title
        _text = text
        self.prompt = prompt
        self.showsKeysBelow = showsKeysBelow
        self.replacingKeys = replacingKeys
        self.voiceOverReturn = voiceOverReturn
    }

    /// Debajo del campo va el resultado de la cuenta. «300−» ya es un importe, no una cuenta sin acabar (ORC-502).
    static func showsResult(_ text: String) -> Bool {
        AmountExpression.hasOperation(text) && Money(parsing: text) == nil
    }

    private var result: Money? {
        AmountExpression.hasOperation(text) ? AmountExpression.evaluate(text) : nil
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            TextField(title, text: $text, prompt: prompt)
                // Mientras se escribe, Outfit en un solo peso, el del estilo (ORC-530).
                .font(style.numbers)
                .decimalInput()
                .accessibilityLabel(title)
                .focused($focused)
                .accessibilityFocused($voiceOverFocused)
                .onChange(of: voiceOverReturn) { voiceOverFocused = true }
            if Self.showsResult(text) {
                Text(result.map { "= " + $0.formatted(options: .standard) } ?? String(localized: "La cuenta no está completa"))
                    .font(Typography.footnote)
                    .foregroundStyle(result == nil ? Palette.negativeText : Palette.labelSecondary)
                    .accessibilityLabel(result.map { String(localized: "Resultado: ") + $0.formatted(options: .standard) } ?? String(localized: "La cuenta no está completa"))
            }
            #if os(iOS)
            if focused, showsKeysBelow { HStack(spacing: Spacing.s8) { keys }.buttonStyle(PillButtonStyle.secondary) }
            #endif
        }
        #if os(iOS)
        .toolbar {
            if focused, !showsKeysBelow {
                ToolbarItemGroup(placement: .keyboard) {
                    if let replacingKeys {
                        Spacer()
                        Button(replacingKeys.title, action: replacingKeys.action).font(Typography.headline)
                        Spacer()
                    } else {
                        keys
                    }
                }
            }
        }
        #endif
    }

    #if os(iOS)
    @ViewBuilder private var keys: some View {
        ForEach(["+", "−", "×", "÷"], id: \.self) { symbol in
            Button(symbol) { text += symbol }
                .font(Typography.headline)
                .accessibilityLabel(Self.spoken(symbol))
        }
        Spacer()
        if let result {
            Button("=") { text = result.plainText }
                .font(Typography.headline)
                .accessibilityLabel("Calcular")
        }
    }
    #endif

    private static func spoken(_ symbol: String) -> String {
        switch symbol {
        case "+": String(localized: "Más")
        case "−": String(localized: "Menos")
        case "×": String(localized: "Por")
        default: String(localized: "Entre")
        }
    }
}
