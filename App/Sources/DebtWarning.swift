import SwiftUI
import STMCore
import STMUI

/// El aviso de una deuda escrita sin el menos en una tarjeta o un préstamo (ORC-502). No es un error: deja guardar igual.
/// La regla es `DebtWithoutMinus`, en STMCore; aquí solo los textos de cada campo. Como `avisoDeDeuda` en Android.
struct DebtWarning: Equatable {
    /// Los dos campos en los que se escribe el saldo de una cuenta.
    enum Field {
        /// «Saldo inicial», al crear o editar la cuenta.
        case opening
        /// «Saldo real», en «Actualizar saldo».
        case actual
    }

    let title: String
    let detail: String
    /// Lo que deja en el campo «Ponerle el menos».
    let withMinus: String

    /// Dice el importe aunque estén ocultos: es el que se acaba de escribir justo encima.
    init?(field: Field, kind: AccountKind, text: String) {
        guard let inFavor = DebtWithoutMinus.inFavor(kind: kind, text: text) else { return nil }
        let amount = inFavor.formatted(options: .standard)
        switch field {
        case .opening:
            title = String(localized: "Así empiezas con \(amount) a tu favor")
            detail = String(localized: "Si es lo que debías, ponle un menos delante.")
        case .actual:
            title = String(localized: "Así queda con \(amount) a tu favor")
            detail = String(localized: "Si es lo que debes, ponle un menos delante.")
        }
        withMinus = DebtWithoutMinus.withMinus(inFavor)
    }

    /// Lo que lee VoiceOver.
    var spoken: String { "\(title). \(detail)" }
}

/// El aviso bajo el campo, con su botón «Ponerle el menos», o nada si no hace falta.
struct DebtWarningView: View {
    let field: DebtWarning.Field
    let kind: AccountKind
    @Binding var text: String
    /// Si no cabe sobre el teclado, su botón va en la barra del teclado y este no se lee: VoiceOver no encuentra dos iguales.
    @Binding var fit: DebtWarningFit
    /// Después de «Ponerle el menos»: el formulario devuelve VoiceOver al campo.
    let applied: () -> Void
    /// El último que se ha leído. Empieza con el que ya estaba al abrir, con lo guardado y no con lo que haya en el campo cuando
    /// salga: ese no interrumpe, VoiceOver llega a él al recorrer la pantalla.
    @State private var heard: String?

    /// `opened`: el aviso de lo guardado, al editar.
    init(field: DebtWarning.Field, kind: AccountKind, text: Binding<String>, fit: Binding<DebtWarningFit>, opened: DebtWarning? = nil,
         applied: @escaping () -> Void = {}) {
        self.field = field
        self.kind = kind
        _text = text
        _fit = fit
        self.applied = applied
        _heard = State(initialValue: opened?.spoken)
    }

    private var warning: DebtWarning? { DebtWarning(field: field, kind: kind, text: text) }

    var body: some View { box }

    @ViewBuilder private var box: some View {
        if let warning {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                Label {
                    VStack(alignment: .leading, spacing: Spacing.s4) {
                        Text(warning.title).font(Typography.footnote.weight(.semibold))
                        Text(warning.detail).font(Typography.footnote).foregroundStyle(Palette.labelSecondary)
                    }
                } icon: {
                    Image(systemName: "exclamationmark.triangle").accessibilityHidden(true)
                }
                .accessibilityElement(children: .combine)
                let button = Button("Ponerle el menos") {
                    text = warning.withMinus
                    applied()
                }
                    .font(Typography.footnote.weight(.semibold))
                    .underline()
                    .buttonStyle(.borderless)
                // Oculto pero en su sitio: el aviso mide lo mismo y no cambia de lado el botón una y otra vez.
                if fit.fits { button } else { button.hidden() }
            }
            .padding(Spacing.s12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.acentoSuave, in: RoundedRectangle(cornerRadius: Radius.interior))
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { fit.warning = $0 }
            .onDisappear { fit.warning = .zero }
            // Se lee una vez, cuando se deja de escribir un segundo; no con cada cifra.
            .task(id: warning.spoken) {
                guard warning.spoken != heard else { return }
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { return }
                heard = warning.spoken
                AccessibilityNotification.Announcement(warning.spoken).post()
            }
        }
    }
}

/// Si el campo y el aviso entero caben sobre el teclado. Si no (en el iPhone, con la letra muy grande), «Ponerle el menos» va
/// en la barra del teclado, en lugar de + − × ÷. Se decide por lo que miden, no por el tamaño de letra.
struct DebtWarningFit: Equatable {
    var field: CGRect = .zero
    var warning: CGRect = .zero
    /// Donde empieza lo que se ve del formulario, bajo su barra.
    var top: CGFloat = 0
    /// Donde empieza el teclado, con su barra. Nulo sin teclado.
    var keyboardTop: CGFloat?

    var fits: Bool {
        guard let keyboardTop, warning != .zero else { return true }
        return warning.maxY - field.minY <= keyboardTop - top
    }
}

extension View {
    /// Mide el campo del saldo para `DebtWarningFit`.
    func measuresDebtField(_ fit: Binding<DebtWarningFit>) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { fit.wrappedValue.field = $0 }
    }

    /// Mide el formulario y el teclado para `DebtWarningFit`. Va en el `Form`.
    @ViewBuilder
    func measuresDebtWarningFit(_ fit: Binding<DebtWarningFit>) -> some View {
        #if os(iOS)
        onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY + $0.safeAreaInsets.top } action: { fit.wrappedValue.top = $0 }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
                guard let end = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                fit.wrappedValue.keyboardTop = end.minY
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
                fit.wrappedValue.keyboardTop = nil
            }
        #else
        self
        #endif
    }
}
