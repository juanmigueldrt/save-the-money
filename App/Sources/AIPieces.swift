import SwiftUI
import STMCore
import STMUI

/// Un aviso de la IA: icono, título, detalle y sus botones debajo. El rojo nunca va solo: siempre hay texto.
struct AINotice<Actions: View>: View {
    enum Tone { case plain, info, error }

    let systemImage: String
    let title: String
    var detail: String?
    /// Lo mismo como se lee, si lleva importes: con «dólares» en vez de «$».
    var spokenTitle: String?
    var spokenDetail: String?
    var tone = Tone.plain
    @ViewBuilder var actions: Actions

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.s12) {
            Image(systemName: systemImage).foregroundStyle(tone == .error ? Palette.error : Palette.texto).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: Spacing.s8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).textStyle(.cuerpoFuerte).foregroundStyle(tone == .error ? Palette.error : Palette.texto)
                        .accessibilityLabel(spokenTitle ?? title)
                    if let detail { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto).accessibilityLabel(spokenDetail ?? detail) }
                }
                .accessibilityElement(children: .combine)
                actions
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(Spacing.s16)
        .background(tone == .error ? Palette.errorSuave : tone == .info ? Palette.acentoSuave : Palette.relleno,
                    in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
    }
}

extension AINotice where Actions == EmptyView {
    init(systemImage: String, title: String, detail: String? = nil, tone: Tone = .plain) {
        self.init(systemImage: systemImage, title: title, detail: detail, tone: tone) { EmptyView() }
    }
}

/// El destello, el ✓ o la llave en su círculo lima.
struct AIBadge: View {
    let systemImage: String

    var body: some View {
        Image(systemName: systemImage).font(.system(size: 17, weight: .semibold)).foregroundStyle(Palette.sobreLima)
            .frame(width: 40, height: 40)
            .background(Palette.lima, in: Circle())
            .accessibilityHidden(true)
    }
}

/// «Ya puedes usar la IA» y su detalle, con el ✓.
struct AIReadyRow: View {
    let title: String
    let detail: String

    var body: some View {
        HStack(spacing: Spacing.s12) {
            AIBadge(systemImage: "checkmark")
            VStack(alignment: .leading, spacing: 2) {
                Text(title).textStyle(.cuerpoFuerte)
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(Palette.texto)
        .accessibilityElement(children: .combine)
    }
}

/// Una frase de ayuda con su icono, en gris.
struct AIFootnote: View {
    let text: String
    var systemImage = "lock"

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.s8) {
            Image(systemName: systemImage).accessibilityHidden(true)
            Text(text).frame(maxWidth: .infinity, alignment: .leading)
        }
        .textStyle(.detalle)
        .foregroundStyle(Palette.texto2)
        .accessibilityElement(children: .combine)
    }
}

/// Un gasto del mes sobre su límite: «8,80 $ de 20 $» y la barra. Se lee de una vez.
struct AISpending: View {
    let title: String
    let spentCents: Int
    let limitCents: Int
    let note: String
    /// La misma nota como se lee: con «dólares» en vez de «$».
    let spokenNote: String

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(title).textStyle(.cabecera)
            BesideOrBelowAmount(spent: Dollars.text(spentCents), limit: String(localized: "de \(Dollars.short(limitCents))"))
            GeometryReader { proxy in
                // Solo es el dibujo: las cifras van en céntimos enteros.
                let share = limitCents > 0 ? min(1, CGFloat(spentCents) / CGFloat(limitCents)) : 1
                ZStack(alignment: .leading) {
                    Capsule().fill(Palette.relleno)
                    Capsule().fill(Palette.lima).frame(width: proxy.size.width * share)
                    Capsule().strokeBorder(Palette.texto, lineWidth: 1)
                }
            }
            .frame(height: 10)
            Text(note).textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
        .foregroundStyle(Palette.texto)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "\(title): \(Dollars.spoken(spentCents)) de \(Dollars.rounded(limitCents)). \(spokenNote)"))
    }

    private struct BesideOrBelowAmount: View {
        let spent: String
        let limit: String
        @Environment(\.dynamicTypeSize) private var dynamicTypeSize

        var body: some View {
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Spacing.s8))
            layout {
                WholeWordsText(spent).numberStyle(.cifra)
                Text(limit).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
        }
    }
}

/// Un interruptor con su detalle debajo.
struct AIToggle: View {
    let title: String
    let detail: String
    let isOn: Binding<Bool>

    var body: some View {
        Toggle(isOn: isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).textStyle(.cuerpo).foregroundStyle(Palette.texto)
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .toggleStyle(.switch)
        .tint(Palette.acento)
    }
}

/// Una fila que lleva a otra pantalla o abre una hoja.
struct AIRowLabel: View {
    let title: String
    let detail: String
    /// El detalle como se lee, si lleva importes: con «dólares» en vez de «$».
    var spokenDetail: String?
    var systemImage = "chevron.right"

    var body: some View {
        HStack(spacing: Spacing.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).textStyle(.cuerpo).foregroundStyle(Palette.texto)
                if !detail.isEmpty { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2).accessibilityLabel(spokenDetail ?? detail) }
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            Image(systemName: systemImage).font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.texto2).accessibilityHidden(true)
        }
        .frame(minHeight: ControlSize.hitTarget)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// Un enlace a la consola de Anthropic: se abre en el navegador.
struct AIConsoleLink: View {
    let title: String
    let url: URL

    var body: some View {
        Link(destination: url) {
            HStack(spacing: Spacing.s4) {
                Text(title).underline().multilineTextAlignment(.leading)
                Image(systemName: "arrow.up.right").accessibilityHidden(true)
            }
            .textStyle(.cuerpoFuerte)
            .foregroundStyle(Palette.texto)
            .frame(minHeight: ControlSize.hitTarget)
            .contentShape(Rectangle())
        }
        .accessibilityHint("Se abre en el navegador")
    }
}

extension View {
    /// Lo lee VoiceOver al aparecer y al cambiar, sin mover el foco.
    func announces(_ text: String) -> some View {
        task(id: text) { AccessibilityNotification.Announcement(text).post() }
    }
}
