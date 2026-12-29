import SwiftUI
import STMCore
import STMUI

/// Fila con icono grande, nombre y una línea de detalle: en «Más», en «Añadir» y en Patrimonio.
struct SectionRow: View {
    let title: String
    let detail: String
    let systemImage: String
    /// Lleva a otra pantalla.
    var hasChevron = false
    @ScaledMetric(relativeTo: .title3) private var iconSize: CGFloat = 22

    var body: some View {
        HStack(spacing: Spacing.s12) {
            Image(systemName: systemImage).font(.system(size: iconSize)).accessibilityHidden(true)
                // El mismo ancho para todos: si no, con letra grande cada nombre empezaría en un sitio.
                .frame(width: max(44, iconSize * 1.5)).frame(minHeight: 44)
            VStack(alignment: .leading, spacing: 2) {
                WholeWordsText(title).textStyle(.cuerpoFuerte)
                WholeWordsText(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .multilineTextAlignment(.leading)
            Spacer(minLength: 0)
            if hasChevron {
                Image(systemName: "chevron.right").font(.system(size: 15, weight: .semibold)).foregroundStyle(Palette.texto2).accessibilityHidden(true)
            }
        }
        .foregroundStyle(Palette.texto)
        .padding(.vertical, Spacing.s4)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// Tarjeta con filas que llevan a otras secciones.
struct SectionLinks<Destination: View>: View {
    let sections: [AppSection]
    let detail: (AppSection) -> String
    @ViewBuilder let destination: (AppSection) -> Destination

    var body: some View {
        VStack(spacing: 0) {
            ForEach(sections) { section in
                if section != sections.first { Divider().overlay(Palette.borde) }
                NavigationLink { destination(section) } label: {
                    SectionRow(title: section.title, detail: detail(section), systemImage: section.systemImage, hasChevron: true)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, Spacing.s16)
        .padding(.vertical, Spacing.s4)
        .background(Palette.superficie, in: RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous))
    }
}

#if os(iOS)
/// Barra de navegación: una píldora con los cuatro destinos y «+» fuera. Flota sobre el contenido y solo el destino abierto enseña su nombre.
struct TabBar: View {
    /// Lo que ocupa por encima del borde seguro: 56 de alto y 8 de aire debajo.
    static let height: CGFloat = 64

    let selection: AppSection
    /// Hay pagos por confirmar: están en Movimientos.
    let hasPending: Bool
    /// «Añadir» está abierto: el «+» es una ✕ (B3).
    var isAdding = false
    let select: (AppSection) -> Void
    let add: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// La pastilla negra va de un destino a otro (B4).
    @Namespace private var pill
    /// Vibra al elegir otro destino; no cuando cambia por un enlace.
    @State private var chosen = 0

    var body: some View {
        HStack(spacing: Spacing.s8) {
            HStack(spacing: 0) {
                ForEach(AppSection.phoneTabs) { tab($0) }
            }
            .padding(Spacing.s4)
            // Liquid Glass con tinte `liquido`; macizo, la sombra solo de la píldora: puesta fuera la llevarían también los botones.
            .cristal(Palette.liquido, solid: Palette.superficie, in: Capsule(), shadow: true)
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(.isTabBar)

            Button(action: add) {
                // Gira hasta ser una ✕; sin movimiento, cambia sin girar.
                Image(systemName: isAdding && reduceMotion ? "xmark" : "plus").font(.system(size: 22, weight: .semibold))
                    .rotationEffect(.degrees(isAdding && !reduceMotion ? 45 : 0))
                    .animation(Motion.tinta(Motion.normal, reduceMotion: reduceMotion), value: isAdding)
                    .foregroundStyle(Palette.sobreAcento)
                    .frame(width: 56, height: 56)
                    .cristal(Palette.liquidoAcento, solid: Palette.acento, in: Circle(), interactive: true, shadow: true)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Añadir")
            .accessibilityShowsLargeContentViewer { Label("Añadir", systemImage: "plus") }
        }
        .frame(height: 56)
        .cristalGroup(spacing: Spacing.s8)
        .padding(.horizontal, Spacing.s16)
        .padding(.bottom, Spacing.s8)
        // La pastilla se desliza; sin movimiento, sale ya en su sitio nuevo y solo se funde (su transición).
        .animation(Motion.recorrido(Motion.normal, reduceMotion: reduceMotion), value: selection)
        .haptic(.selection, trigger: chosen)
    }

    private func tab(_ section: AppSection) -> some View {
        let isOpen = section == selection, warns = hasPending && section == .movements
        return Button {
            if !isOpen { chosen += 1 }
            select(section)
        } label: {
            HStack(spacing: 6) {
                Image(systemName: section.systemImage).font(.system(size: 19, weight: .medium))
                // La barra no crece con la letra: el nombre se ajusta a lo que cabe.
                if isOpen {
                    Text(section.title).textStyle(.detalleFuerte).lineLimit(1).minimumScaleFactor(0.7)
                        .transition(.opacity.animation(Motion.tinta(Motion.rapido, reduceMotion: reduceMotion)))
                }
            }
            .foregroundStyle(isOpen ? Palette.sobreContraste : Palette.texto)
            .padding(.horizontal, isOpen ? Spacing.s12 : 0)
            .frame(minWidth: ControlSize.hitTarget, maxWidth: isOpen ? nil : .infinity, minHeight: 48)
            .background {
                if isOpen {
                    if reduceMotion {
                        Capsule().fill(Palette.contraste).transition(.opacity.animation(Motion.fundido))
                    } else {
                        Capsule().fill(Palette.contraste).matchedGeometryEffect(id: "pill", in: pill)
                    }
                }
            }
            .overlay(alignment: .top) {
                if warns, !isOpen { Circle().fill(Palette.error).frame(width: 8, height: 8).offset(x: 12, y: 8) }
            }
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        .layoutPriority(isOpen ? 1 : 0)
        .accessibilityLabel(warns ? String(localized: "\(section.title), hay pagos por confirmar") : section.title)
        .accessibilityAddTraits(isOpen ? .isSelected : [])
        .accessibilityShowsLargeContentViewer { Label(section.title, systemImage: section.systemImage) }
    }
}

/// «Añadir», desde «+»: lo que se puede apuntar y, al elegir, su formulario.
enum Adding: Identifiable, Hashable {
    case menu, expense, income, payment, subscription, loan, goal, circle

    static let choices: [Adding] = [.expense, .income, .payment, .subscription, .loan, .goal, .circle]

    var id: Self { self }

    var title: String {
        switch self {
        case .menu: String(localized: "Añadir")
        case .expense: String(localized: "Gasto")
        case .income: String(localized: "Ingreso")
        case .payment: String(localized: "Pago")
        case .subscription: String(localized: "Suscripción")
        case .loan: String(localized: "Préstamo")
        case .goal: String(localized: "Meta")
        case .circle: String(localized: "Junta")
        }
    }

    fileprivate var detail: String {
        switch self {
        case .menu: ""
        case .expense: String(localized: "Lo más usado")
        case .income: String(localized: "Nómina, venta o devolución")
        case .payment: String(localized: "Una vez o cada mes")
        case .subscription: String(localized: "Mensual o anual")
        case .loan: String(localized: "Me deben o debo")
        case .goal: String(localized: "Para ahorrar por tu cuenta")
        case .circle: String(localized: "Bote común o por turnos")
        }
    }

    fileprivate var systemImage: String {
        switch self {
        case .menu: "plus"
        case .expense: "cart"
        case .income: "banknote"
        case .payment: AppSection.payments.systemImage
        case .subscription: AppSection.subscriptions.systemImage
        case .loan: AppSection.loans.systemImage
        case .goal: AppSection.goals.systemImage
        case .circle: "person.2"
        }
    }
}

struct AddingSheet: View {
    @Binding var adding: Adding?
    /// La hoja se queda con lo suyo: `adding` ya es nil mientras se cierra.
    let step: Adding

    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning
    @Environment(LoanModel.self) private var loans
    @Environment(CircleModel.self) private var circles

    var body: some View {
        switch step {
        case .menu:
            PanelSheet(title: step.title) {
                VStack(spacing: 0) {
                    ForEach(Adding.choices) { choice in
                        let isEnabled = isReady(choice)
                        Button { adding = choice } label: {
                            SectionRow(title: choice.title, detail: choice.detail, systemImage: choice.systemImage)
                        }
                        .buttonStyle(.plain)
                        .disabled(!isEnabled)
                        .opacity(isEnabled ? 1 : 0.4)
                    }
                }
            }
        case .expense, .income:
            // Un movimiento necesita una cuenta: sin ninguna, primero se crea.
            if finance.activeAccounts.isEmpty {
                AccountFormView(account: nil)
            } else {
                MovementFormView(movement: nil, accountId: nil, startsAsIncome: step == .income)
            }
        case .payment: RecurringFormView(series: nil, initialKind: .essential)
        case .subscription: RecurringFormView(series: nil, initialKind: .subscription)
        case .loan: LoanFormView(loan: nil, direction: .owedToMe)
        case .goal: GoalFormView(goal: nil)
        case .circle: CircleFormView(circle: nil)
        }
    }

    /// Como en cada sección: hasta que no ha llegado lo que hay, no se apunta nada.
    private func isReady(_ choice: Adding) -> Bool {
        switch choice {
        case .menu: true
        case .expense, .income: finance.hasLoaded
        case .payment, .subscription, .goal: planning.isLoaded
        case .loan: loans.isLoaded
        case .circle: circles.isLoaded
        }
    }
}

/// La pila de una pestaña, en UIKit. SwiftUI no deja volver al principio de lo que se abre con `NavigationLink { … }`, y el sitio
/// que se reserva fuera de un `NavigationStack` no llega a lo que se desplaza dentro.
@MainActor
final class TabStack {
    fileprivate(set) weak var controller: UINavigationController?

    /// Como al tocar la pestaña abierta en la barra del sistema.
    func popToRoot() { controller?.popToRootViewController(animated: !UIAccessibility.isReduceMotionEnabled) }
}

/// Va detrás de la primera pantalla de cada pestaña: encuentra su pila y le reserva abajo el sitio de la barra.
struct TabStackReader: UIViewControllerRepresentable {
    let stack: TabStack?
    let bottomInset: CGFloat

    func makeUIViewController(context: Context) -> Finder { Finder() }

    func updateUIViewController(_ finder: Finder, context: Context) {
        finder.stack = stack
        finder.bottomInset = bottomInset
        finder.apply()
    }

    final class Finder: UIViewController {
        fileprivate var stack: TabStack?
        fileprivate var bottomInset: CGFloat = 0

        override func viewWillAppear(_ animated: Bool) {
            super.viewWillAppear(animated)
            apply()
        }

        fileprivate func apply() {
            guard let navigationController else { return }
            stack?.controller = navigationController
            navigationController.additionalSafeAreaInsets.bottom = bottomInset
        }
    }
}
#else
/// Barra lateral: las secciones, los paneles de la persona debajo de «Panel» y, abajo, Ajustes.
struct Sidebar: View {
    @Binding var selection: AppSection
    let newPanel: () -> Void

    @Environment(DashboardModel.self) private var dashboards
    @FocusState private var isFocused: Bool

    /// Lo que se abre desde Patrimonio no tiene fila: se marca la suya.
    private var marked: AppSection { AppSection.insideNetWorth.contains(selection) ? .netWorth : selection }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 2) {
                brand
                ForEach(AppSection.sidebar) { section in
                    row(section)
                    if section == .summary { panels }
                }
            }
            .padding(.horizontal, Spacing.s12)
            .padding(.bottom, Spacing.s12)
        }
        .scrollBounceBehavior(.basedOnSize)
        // Desde macOS 26 la barra lateral es Liquid Glass y flota: la pinta el sistema.
        .safeAreaInset(edge: .bottom, spacing: 0) {
            row(.settings).padding(Spacing.s12).background(Cristal.isOn ? Color.clear : Palette.superficie)
        }
        .background(Cristal.isOn ? Color.clear : Palette.superficie)
        .focusable()
        .focused($isFocused)
        .focusEffectDisabled()
        .onKeyPress(keys: [.upArrow, .downArrow]) { press in
            let all = AppSection.sidebar + [.settings]
            guard let index = all.firstIndex(of: marked) else { return .ignored }
            selection = all[max(0, min(all.count - 1, index + (press.key == .upArrow ? -1 : 1)))]
            return .handled
        }
    }

    /// El nombre dibujado, sin el icono al lado (guía de marca).
    private var brand: some View {
        Logotipo()
            .frame(minHeight: 28, alignment: .leading)
            .padding(.horizontal, Spacing.s12)
            .padding(.vertical, Spacing.s8)
    }

    private func row(_ section: AppSection) -> some View {
        let isOpen = section == marked
        return Button { selection = section } label: { Label(section.title, systemImage: section.systemImage) }
            .buttonStyle(SidebarRowStyle(isOpen: isOpen, hasRing: isOpen && isFocused))
            .accessibilityAddTraits(isOpen ? .isSelected : [])
    }

    @ViewBuilder private var panels: some View {
        ForEach(dashboards.all) { panel in
            let isCurrent = panel.id == dashboards.current.id
            Button {
                dashboards.open(panel.id)
                selection = .summary
            } label: {
                Label { Text(panel.name).lineLimit(1) } icon: { Image(systemName: isCurrent ? "circle.fill" : "circle").imageScale(.small) }
            }
            .buttonStyle(SidebarRowStyle(isStrong: isCurrent, minHeight: 32))
            .accessibilityAddTraits(isCurrent ? .isSelected : [])
            .disabled(dashboards.isEditing)
        }
        Button(action: newPanel) { Label("Nuevo panel", systemImage: "plus") }
            .buttonStyle(SidebarRowStyle(minHeight: 32))
            .disabled(dashboards.isEditing)
    }
}

private struct SidebarRowStyle: ButtonStyle {
    var isOpen = false
    var isStrong = false
    var hasRing = false
    var minHeight: CGFloat = 36
    @Environment(\.isEnabled) private var isEnabled
    @State private var isHovered = false

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
        configuration.label
            .labelStyle(SidebarLabelStyle())
            .textStyle(isOpen || isStrong ? .detalleFuerte : .detalle)
            .foregroundStyle(isOpen ? Palette.sobreContraste : Palette.texto)
            .padding(.horizontal, Spacing.s12)
            .frame(maxWidth: .infinity, minHeight: minHeight, alignment: .leading)
            .background(isOpen ? Palette.contraste : configuration.isPressed ? Palette.rellenoFuerte : isHovered ? Palette.relleno : .clear, in: shape)
            .overlay { if hasRing { shape.strokeBorder(Palette.foco, lineWidth: 3).padding(-5).allowsHitTesting(false) } }
            .opacity(isEnabled ? 1 : 0.4)
            .contentShape(shape)
            .onHover { isHovered = $0 }
    }
}

/// Todos los nombres empiezan en la misma línea, mida lo que mida el icono.
private struct SidebarLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: Spacing.s8) {
            configuration.icon.font(.system(size: 14, weight: .medium)).frame(width: 20)
            configuration.title
        }
    }
}
#endif
