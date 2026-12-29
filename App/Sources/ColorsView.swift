import SwiftUI
import STMCore
import STMUI

/// «Colores»: la pareja de colores de la app (ORC-529, páginas «Móvil · Colores» y «Mac · Colores» del diseño). Cambia al
/// tocar, sin botón de guardar, y el aviso deja deshacerlo. Se guarda en la cuenta; sin conexión, se ve aquí y se guarda al
/// volver. En iPhone se abre desde Ajustes; en Mac, en una hoja con «Listo».
struct ColorsView: View {
    var isSheet = false

    @Environment(SessionModel.self) private var session
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    /// La que había antes del último cambio, para «Deshacer». Nil sin aviso.
    @State private var previous: ColorPair?

    private var colors: ColorsModel { session.colors }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                if isSheet {
                    WholeWordsText("Colores").textStyle(.encabezado).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                }
                if colors.unsaved { offlineNotice }
                ColorsSample()
                options
                Group {
                    Text("Ingresos, gastos y avisos no cambian: así siempre se entienden igual.")
                    Text("Se guarda en tu perfil. En tu hogar, cada persona ve los suyos.")
                }
                .textStyle(.detalle)
                .foregroundStyle(Palette.texto2)
                if isSheet {
                    HStack {
                        Spacer()
                        Button("Listo") { dismiss() }.buttonStyle(PillButtonStyle.accent).keyboardShortcut(.defaultAction)
                    }
                }
            }
            .pageLayout()
        }
        .background(isSheet ? Palette.superficie : Palette.fondo)
        .navigationTitle("Colores")
        .overlay(alignment: .bottom) { snackbar }
        // El guardado sigue en el modelo aunque se salga de aquí; el aviso de un rechazo, en cambio, es de esta pantalla.
        .onDisappear { colors.forgetRejection() }
        // Rechazado: vuelve la de antes, y ya no hay nada que deshacer.
        .onChange(of: colors.rejection) { _, rejection in if rejection != nil { previous = nil } }
    }

    private var offlineNotice: some View {
        HStack(spacing: Spacing.s12) {
            Image(systemName: "wifi.slash").accessibilityHidden(true)
            Text("Ya los ves aquí. Al volver la conexión se guardan en tu perfil.").textStyle(.detalleFuerte)
            Spacer(minLength: 0)
        }
        .foregroundStyle(Palette.texto)
        .padding(Spacing.s12)
        .background(Palette.superficie, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
        .overlay { RoundedRectangle(cornerRadius: Radius.interior, style: .continuous).strokeBorder(Palette.bordeControl, lineWidth: 1) }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private var options: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: Spacing.s8)) : AnyLayout(HStackLayout(alignment: .top, spacing: Spacing.s8))
        layout {
            ForEach(ColorPair.allCases, id: \.self) { pair in
                ColorPairOption(pair: pair, isChosen: pair == colors.pair) { choose(pair, withUndo: true) }
            }
        }
    }

    private func choose(_ pair: ColorPair, withUndo: Bool) {
        let before = colors.pair
        guard pair != before else { return }
        previous = withUndo ? before : nil
        colors.choose(pair)
    }

    @ViewBuilder private var snackbar: some View {
        if let rejection = colors.rejection {
            Snackbar(text: rejection.text ?? "", isError: true) { colors.forgetRejection() }
        } else if let previous {
            Snackbar(text: String(localized: "Colores: \(colors.pair.title)"), undo: { choose(previous, withUndo: false) },
                     close: { self.previous = nil })
            .id(colors.pair)
        }
    }
}

/// «Así se ve»: una meta, pagado, vence, un interruptor y el «+», con la pareja que se ve ahora. Solo es dibujo.
private struct ColorsSample: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            Text("Así se ve").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: Spacing.s12) {
                HStack(spacing: Spacing.s12) {
                    Image(systemName: "beach.umbrella").font(.title2).foregroundStyle(Palette.texto)
                    VStack(alignment: .leading, spacing: 6) {
                        let label = Text("Vacaciones"), share = Text(verbatim: "57\u{00A0}%")
                        if dynamicTypeSize.isAccessibilitySize {
                            label
                            share
                        } else {
                            HStack { label; Spacer(); share }
                        }
                        GeometryReader { proxy in
                            ZStack(alignment: .leading) {
                                Capsule().fill(Palette.relleno)
                                Capsule().fill(Palette.lima).frame(width: proxy.size.width * 0.57)
                                    .overlay(alignment: .leading) { Capsule().strokeBorder(Palette.texto, lineWidth: 1).frame(width: proxy.size.width * 0.57) }
                            }
                        }
                        .frame(height: 8)
                    }
                    .textStyle(.cuerpoFuerte)
                    .foregroundStyle(Palette.texto)
                }
                HStack(spacing: Spacing.s12) {
                    Image(systemName: "checkmark").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.sobreLima)
                        .frame(width: 28, height: 28)
                        .background(Palette.lima, in: Circle())
                        .overlay { Circle().strokeBorder(Palette.texto, lineWidth: 1) }
                    // Es una muestra de 28 puntos: con letra grande encoge en vez de quedarse en «…».
                    Text(verbatim: "23").textStyle(.detalleFuerte).foregroundStyle(Palette.sobreAcento)
                        .lineLimit(1).minimumScaleFactor(0.5)
                        .frame(width: 28, height: 28)
                        .background(Palette.acento, in: Circle())
                    Spacer()
                    Toggle("", isOn: .constant(true)).labelsHidden().toggleStyle(AccentToggleStyle()).allowsHitTesting(false)
                    Image(systemName: "plus").font(.system(size: 17, weight: .semibold)).foregroundStyle(Palette.sobreAcento)
                        .frame(width: 40, height: 40)
                        .background(Palette.acento, in: Circle())
                }
            }
            .accessibilityHidden(true)
        }
        .card()
    }
}

/// Una pareja: sus dos colores, su nombre y cuáles son. VoiceOver lee «Chicle, Rosa y amarillo» y si está elegida.
private struct ColorPairOption: View {
    let pair: ColorPair
    let isChosen: Bool
    let choose: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous)
        Button(action: choose) {
            VStack(alignment: .leading, spacing: Spacing.s8) {
                HStack {
                    ZStack(alignment: .leading) {
                        Circle().fill(Palette.acento(of: pair)).frame(width: 24, height: 24)
                        Circle().fill(Palette.lima(of: pair)).frame(width: 24, height: 24)
                            .overlay { Circle().strokeBorder(Palette.texto, lineWidth: 1) }
                            .offset(x: 12)
                    }
                    .frame(width: 36, height: 24, alignment: .leading)
                    Spacer()
                    if isChosen { Image(systemName: "checkmark").font(.system(size: 17, weight: .semibold)) }
                }
                Text(pair.title).textStyle(.cuerpoFuerte)
                Text(pair.detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .foregroundStyle(Palette.texto)
            .padding(Spacing.s16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.superficie, in: shape)
            .overlay { if isChosen { shape.strokeBorder(Palette.texto, lineWidth: 2) } }
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: "\(pair.title), \(pair.detail)"))
        .accessibilityAddTraits(isChosen ? [.isButton, .isSelected] : .isButton)
    }
}
