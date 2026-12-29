import SwiftUI
import STMCore
import STMUI

// Piezas de metas y juntas que comparten sus pantallas y las tarjetas del panel.

/// Progreso en bloques; el último lleno puede ir a medias. No se lee: al lado va siempre la cifra.
struct BlockBar: View {
    let fraction: Double
    var count = 10
    var height: CGFloat = 32

    var body: some View {
        HStack(spacing: Spacing.s4) {
            ForEach(0..<count, id: \.self) { index in
                let filled = min(1, max(0, fraction * Double(count) - Double(index)))
                // Un resto minúsculo no se vería: el bloque queda vacío.
                let hasFill = filled > 0.05
                let shape = RoundedRectangle(cornerRadius: Radius.grafico, style: .continuous)
                Palette.relleno
                    .overlay(alignment: .bottom) {
                        if hasFill { Rectangle().fill(Palette.lima).stroke(Palette.texto, lineWidth: 1).frame(height: height * filled) }
                    }
                    .clipShape(shape)
                    .overlay(shape.strokeBorder(hasFill ? Palette.texto : Palette.bordeControl, lineWidth: 1))
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// Un turno de cobro según el orden que apuntó la persona. Los pasados, en gris: no se dice si cobraron, porque la app no lo sabe.
/// El de ahora, macizo; el propio, con aro grueso y «Tú».
struct TurnCell: View {
    enum Caption { case none, date, name }

    let item: CircleProgress
    let number: Int
    var side: CGFloat = 36
    var caption = Caption.date
    @ScaledMetric(relativeTo: .footnote) private var percent: CGFloat = 100

    var body: some View {
        // El círculo crece con la letra, hasta donde deja sitio a los demás.
        let side = side * min(1.5, max(1, percent / 100)), isBold = isNow || isMine
        VStack(spacing: Spacing.s4) {
            circle.frame(width: side, height: side)
            if caption != .none {
                Text(caption == .name ? who : when)
                    .textStyle(isBold ? .detalleFuerte : .detalle)
                    .foregroundStyle(isBold ? Palette.texto : Palette.texto2)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(isNow ? "Turno \(number), \(who), \(when), ahora" : "Turno \(number), \(who), \(when)")
    }

    private var isMine: Bool { number == item.myTurn }
    private var isNow: Bool { number == item.currentTurn && !item.isFinished }
    private var isPast: Bool { number < item.currentTurn || item.isFinished }
    private var who: String { isMine ? String(localized: "Tú") : item.circle.turns?[number - 1] ?? "" }

    /// «Ene» si cambia cada mes; si no, «5 ene».
    private var when: String {
        let day = item.turnDay(number)
        return item.circle.cadence == .month ? MonthKey(day).shortName.prefix(3).capitalized : day.shortText
    }

    private var circle: some View {
        ZStack {
            Circle().fill(isNow ? Palette.contraste : isPast ? Palette.relleno : Palette.superficie)
            if !isNow, !isPast { Circle().strokeBorder(isMine ? Palette.texto : Palette.bordeControl, lineWidth: isMine ? 2.5 : 1) }
            // En los círculos pequeños «Tú» no cabe: es un punto.
            if isMine, side < 30 {
                Circle().frame(width: 8, height: 8)
            } else {
                Text(isMine ? String(localized: "Tú") : "\(number)").textStyle(side < 30 ? .micro : .detalleFuerte).lineLimit(1).minimumScaleFactor(0.6)
            }
        }
        .foregroundStyle(isNow ? Palette.sobreContraste : isPast ? Palette.texto2 : Palette.texto)
    }
}

/// Los turnos que caben en una fila, con el que está en curso siempre entre ellos.
struct TurnRow: View {
    let item: CircleProgress
    var fitting = 5
    var side: CGFloat = 36
    var caption = TurnCell.Caption.date

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(item.turns(fitting: fitting), id: \.self) { TurnCell(item: item, number: $0, side: side, caption: caption) }
        }
    }
}

/// El icono de una meta o de una junta, sobre su mancha lima.
struct SavingsIcon: View {
    let systemImage: String

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: 18))
            .foregroundStyle(Palette.sobreLima)
            .frame(width: 40, height: 40)
            .background(Palette.lima, in: Circle())
            .accessibilityHidden(true)
    }
}

/// Un dato a la izquierda y otro a la derecha o, con la letra grande, debajo.
struct PairRow<Leading: View, Trailing: View>: View {
    @ViewBuilder var leading: Leading
    @ViewBuilder var trailing: Trailing
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if typeSize >= .xxxLarge {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                leading
                trailing
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            HStack(spacing: Spacing.s8) {
                leading.frame(maxWidth: .infinity, alignment: .leading)
                trailing.layoutPriority(1)
            }
        }
    }
}

/// Un botón propio arriba a la derecha de su tarjeta, en Mac.
struct SavingsCardAction {
    let title: String
    let isAccent: Bool
    let perform: () -> Void

    var style: PillButtonStyle {
        PillButtonStyle(fill: isAccent ? Palette.acento : Palette.relleno, foreground: isAccent ? Palette.sobreAcento : Palette.texto,
                        minHeight: CircleButtonStyle.side)
    }
}

/// La tarjeta de una meta o de una junta en la lista: toda ella la abre.
struct SavingsCard<Content: View>: View {
    let systemImage: String
    let title: String
    let detail: String
    var percent: Int?
    var action: SavingsCardAction?
    let open: () -> Void
    @ViewBuilder var content: Content
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Button(action: open) { face }
            .buttonStyle(CardPressStyle(tone: .normal))
            // Encima y no dentro: toda la tarjeta es un botón.
            .overlay(alignment: .topTrailing) {
                if let action { Button(action.title, action: action.perform).buttonStyle(action.style).padding(Spacing.s16) }
            }
    }

    private var face: some View {
        let isLarge = typeSize >= .xxxLarge
        return VStack(alignment: .leading, spacing: Spacing.s12) {
            HStack(spacing: Spacing.s12) {
                SavingsIcon(systemImage: systemImage)
                VStack(alignment: .leading, spacing: 2) {
                    WholeWordsText(title).textStyle(.cuerpoFuerte)
                    Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                if let action {
                    // El sitio del botón.
                    Text(action.title).textStyle(.detalleFuerte).padding(.horizontal, Spacing.s16).hidden()
                } else if !isLarge {
                    percentText
                }
            }
            if isLarge { percentText }
            content
        }
        .multilineTextAlignment(.leading)
        .foregroundStyle(Palette.texto)
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(CardShape.shape)
    }

    @ViewBuilder private var percentText: some View {
        if let percent { Text("\(percent) %").numberStyle(.cifra).lineLimit(1).fixedSize() }
    }
}
