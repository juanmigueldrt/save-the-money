import XCTest
import SwiftUI
import STMCore
@testable import SaveTheMoney

/// «Deshacer» de lo último (docs/decisiones/deshacer.md) y la ficha del dinero (D1 a D13), con dos casos que dieron problemas en
/// Android: que falle el guardado con la ficha en el aire y tocar otra cosa antes de que acabe. Datos inventados.
@MainActor
final class DeshacerYDineroTests: XCTestCase {
    // MARK: - «Deshacer»

    func testDeshacerQuitaElAvisoYSoloSeHaceUnaVez() async {
        let undo = UndoCenter()
        var times = 0
        undo.offer("Gasto apuntado") { times += 1 }
        XCTAssertEqual(undo.notice?.action, "Deshacer")
        let first = await undo.undo()
        let second = await undo.undo()
        XCTAssertTrue(first)
        XCTAssertFalse(second)
        XCTAssertEqual(times, 1)
        XCTAssertNil(undo.notice)
    }

    func testSinConexionElAvisoSeQuedaYReintentarSiguePorDondeSeQuedo() async {
        let undo = UndoCenter()
        var online = false
        undo.offer("Gasto apuntado") { if !online { throw AppError.network } }
        let first = await undo.undo()
        XCTAssertFalse(first)
        XCTAssertEqual(undo.failure, .offline)
        XCTAssertEqual(undo.notice?.action, "Reintentar")
        XCTAssertEqual(undo.notice?.stays, true)
        online = true
        let second = await undo.undo()
        XCTAssertTrue(second)
        XCTAssertNil(undo.notice)
    }

    func testSiHaCambiadoNoSeTocaYNoSeOfreceRepetir() async {
        let undo = UndoCenter()
        undo.offer("Préstamo apuntado") { throw AppError.movementChanged }
        await undo.undo()
        XCTAssertEqual(undo.failure, .changed)
        XCTAssertEqual(undo.notice?.text, UndoCenter.changedText)
        XCTAssertNil(undo.notice?.action)
        XCTAssertFalse(undo.canUndo)
    }

    func testMientrasSeDeshaceNoSePuedeVolverATocarYUnGuardadoNuevoSeQuedaSuAviso() async {
        let undo = UndoCenter()
        let gate = Gate()
        var times = 0
        undo.offer("Gasto apuntado") {
            times += 1
            await gate.wait()
            throw AppError.network
        }
        let running = Task { await undo.undo() }
        await settle()
        XCTAssertTrue(undo.isBusy)
        let again = Task { await undo.undo() }
        await settle()
        XCTAssertEqual(times, 1, "El segundo toque no hace nada")
        undo.offer("Ingreso apuntado") {}
        gate.open()
        _ = await running.value
        let second = await again.value
        XCTAssertFalse(second)
        XCTAssertFalse(undo.isBusy)
        // El fallo era del anterior: el aviso es del último guardado.
        XCTAssertNil(undo.failure)
        XCTAssertEqual(undo.notice?.text, "Ingreso apuntado")
    }

    func testDevolverAComoEstabaCuentaComoHechoSiYaEstabaAsi() async throws {
        let undo = UndoCenter()
        var loaded: Fila? = Fila(updatedAt: "v1", isSet: true)
        try await undo.change("Marcado como devuelto", save: { Fila(updatedAt: "v1", isSet: true) }, read: { loaded },
                              asBefore: { !$0.isSet }, revert: { _ in
            // Se perdió la respuesta: el servidor ya lo había devuelto y lo cargado es lo de ahora.
            loaded = Fila(updatedAt: "v2", isSet: false)
            throw AppError.movementChanged
        })
        let done = await undo.undo()
        XCTAssertTrue(done)
        XCTAssertNil(undo.notice)
    }

    func testSiElServidorRechazaLaVersionYNoSeSabeQueHayEsUnFalloDeConexion() async throws {
        let undo = UndoCenter()
        try await undo.change("Cobro apuntado", save: { Fila(updatedAt: "v1", isSet: true) }, read: { Fila(updatedAt: "v1", isSet: true) },
                              asBefore: { !$0.isSet }, revert: { _ in throw AppError.movementChanged })
        await undo.undo()
        XCTAssertEqual(undo.failure, .offline)
    }

    // MARK: - La ficha del dinero

    private func flight(reduceMotion: Bool = false) -> MoneyFlight {
        let flight = MoneyFlight()
        flight.reduceMotion = reduceMotion
        flight.animate = { _, body in body() }
        // Lo demás no espera; lo de la conexión muy lenta, sí, para que no se corte solo.
        flight.sleep = { duration in
            if duration == MoneyFlight.longest { try? await Task.sleep(for: .seconds(30)) } else { await Task.yield() }
        }
        flight.put("cobro", id: UUID(), frame: CGRect(x: 20, y: 100, width: 120, height: 40))
        flight.put("turno", id: UUID(), frame: CGRect(x: 200, y: 400, width: 60, height: 60))
        return flight
    }

    private let trip = MoneyTrip(amount: Money(minor: 12_000), routes: [MoneyRoute(from: MoneyStop(key: "cobro", side: .beside),
                                                                                    to: MoneyStop(key: "turno", side: .center))])

    func testSiFallaElGuardadoConLaFichaEnElAireVuelveDondeSalioYLasCifrasNoCambian() async throws {
        let flight = flight()
        let gate = Gate()
        let saving = Task {
            try await flight.carry(trip) {
                await gate.wait()
                throw AppError.network
            }
        }
        await settle()
        XCTAssertTrue(flight.holdsFigures)
        let chip = try XCTUnwrap(flight.chips.first)
        XCTAssertEqual(chip.progress, 1, "Espera en el aire sobre donde llega")
        gate.open()
        do {
            try await saving.value
            XCTFail("El error llega a quien guarda")
        } catch {}
        await settle()
        XCTAssertFalse(flight.holdsFigures)
        XCTAssertEqual(chip.progress, 0, "Vuelve a donde salió")
        XCTAssertEqual(chip.ink, 0, "Y se apaga")
    }

    func testTocarOtraCosaAntesDeQueAcabeCortaLaPrimeraFicha() async throws {
        let flight = flight()
        let first = Gate()
        let firstSave = Task { try await flight.carry(trip) { await first.wait() } }
        await settle()
        let firstChip = try XCTUnwrap(flight.chips.first)
        let second = Gate()
        let secondSave = Task { try await flight.carry(trip.reversed()) { await second.wait() } }
        await settle()
        XCTAssertEqual(firstChip.ink, 0, "La primera se apaga en cuanto sale la segunda")
        XCTAssertEqual(flight.chips.last?.from.key, "turno")
        // La primera termina su guardado después: no cambia nada de la segunda.
        first.open()
        try await firstSave.value
        await settle()
        XCTAssertTrue(flight.holdsAll, "La segunda sigue esperando")
        second.open()
        try await secondSave.value
        await settle()
        XCTAssertFalse(flight.holdsAll)
    }

    func testSinLosDosSitiosALaVistaNoHayViajeYSoloSeGuarda() async throws {
        let flight = flight()
        flight.screenChanged()
        let lejos = MoneyTrip(amount: Money(minor: 500), routes: [MoneyRoute(from: MoneyStop(key: "cobro"), to: MoneyStop(key: "otra"))])
        let saved = try await flight.carry(lejos) { 7 }
        XCTAssertEqual(saved, 7)
        XCTAssertTrue(flight.chips.isEmpty)
        XCTAssertFalse(flight.holdsAll)
    }

    func testConReducirMovimientoLaFichaNoViajaSaleJuntoALaQueRecibe() async {
        let flight = flight(reduceMotion: true)
        let gate = Gate()
        let saving = Task { try await flight.carry(trip) { await gate.wait() } }
        await settle()
        XCTAssertEqual(flight.chips.first?.progress, 1)
        XCTAssertEqual(flight.chips.first?.scale, 1, "Sin escalas")
        gate.open()
        _ = try? await saving.value
    }

    func testAlSoltarUnFormularioLasCifrasEsperanALaFichaYLuegoCambian() async {
        let flight = flight()
        flight.release(trip)
        XCTAssertTrue(flight.holdsFigures, "Desde ya, antes de que se cierre la hoja")
        XCTAssertFalse(flight.holdsAll)
        await settle()
        XCTAssertFalse(flight.holdsFigures)
    }

    func testLaCifraQueEsElPropioDineroNoSeVeMientrasViaja() async {
        let flight = flight()
        let fila = MoneyTrip(amount: Money(minor: -300), routes: [MoneyRoute(from: MoneyStop(key: "cobro"),
                                                                             to: MoneyStop(key: "turno", isGap: true))])
        flight.release(fila)
        XCTAssertTrue(flight.isMissing("turno"))
        XCTAssertFalse(flight.isMissing("cobro"))
    }

    func testConLosImportesOcultosLaFichaLlevaPuntos() {
        let before = Money.display
        defer { Money.display = before }
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        XCTAssertFalse(Money(minor: 12_000).formatted().contains("120"))
    }

    func testLaFichaNoSeSaleDeLaPantalla() {
        let chip = CGSize(width: 100, height: 36)
        let corner = chipOrigin(figure: CGRect(x: 300, y: 50, width: 70, height: 30), chip: chip, width: 375, side: .beside)
        XCTAssertLessThanOrEqual(corner.x + chip.width, 375 - 12)
        XCTAssertEqual(corner.y, 65 - 18)
        let left = chipOrigin(figure: CGRect(x: 0, y: 0, width: 40, height: 20), chip: chip, width: 375, side: .leading)
        XCTAssertEqual(left.x, 4)
    }

    #if os(macOS)
    /// En Mac una hoja es otra ventana: la cifra de la hoja y la capa de fichas, en la ventana de debajo, se miden en la pantalla.
    /// Medida en su ventana, la ficha que sale de una hoja salía de la esquina de la ventana de debajo.
    func testEnMacLaCifraDeUnaHojaSeMideEnLaPantalla() {
        func window(at origin: CGPoint) -> NSWindow {
            let window = NSWindow(contentRect: CGRect(origin: origin, size: CGSize(width: 400, height: 300)),
                                  styleMask: [.borderless], backing: .buffered, defer: true)
            window.contentView = NSHostingView(rootView: Color.clear)
            return window
        }
        let below = window(at: CGPoint(x: 100, y: 100))
        let sheet = window(at: CGPoint(x: 160, y: 140))
        let figure = CGRect(x: 20, y: 30, width: 80, height: 40)
        let fromSheet = onScreen(figure, in: sheet)
        let layer = onScreen(CGRect(x: 0, y: 0, width: 400, height: 300), in: below)
        XCTAssertEqual(fromSheet.size, figure.size)
        XCTAssertEqual(fromSheet.minX - layer.minX, 60 + 20)
        XCTAssertEqual(fromSheet.minY - layer.minY, -40 + 30, "La hoja está 40 más arriba que la ventana de debajo")
    }
    #endif

    // MARK: -

    /// Deja correr lo que haya en cola.
    private func settle() async {
        for _ in 0..<40 { await Task.yield() }
    }
}

/// Una fila con versión y un estado que se cambia y se deshace.
private struct Fila: Versioned {
    var updatedAt: String?
    var isSet: Bool
}

/// Una puerta que se abre desde la prueba.
@MainActor
private final class Gate {
    private var isOpen = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if isOpen { return }
        await withCheckedContinuation { waiting.append($0) }
    }

    func open() {
        isOpen = true
        waiting.forEach { $0.resume() }
        waiting = []
    }
}
