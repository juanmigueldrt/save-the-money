import XCTest
@testable import STMCore

/// La propuesta con los cambios de la persona: lo mismo que `RevisionIaTest.kt`. Datos inventados.
final class IARevisionTests: XCTestCase {
    private let cuenta = UUID(), hogar = UUID(), ocio = UUID(), casa = UUID()

    private func fila(_ linea: Int, _ dia: String, _ concepto: String, _ importe: Int) -> CSVImportRow {
        CSVImportRow(line: linea, draft: MovementDraft(accountId: cuenta, bookedOn: CalendarDay(iso: dia)!, amount: Money(minor: importe),
                                                       description: concepto), issue: nil)
    }

    private var filas: [CSVImportRow] {
        [fila(1, "2026-08-05", "MUSICA INVENTADA", -999), fila(2, "2026-09-05", "MUSICA INVENTADA", -999), fila(3, "2026-10-05", "MUSICA INVENTADA", -999),
         fila(4, "2026-10-06", "TASA INVENTADA", -4000), fila(5, "2026-10-07", "NOMINA", 100_000)]
    }

    private var respuesta: AIAnswer {
        AIAnswer(understood: true, picks: [1, 2, 3].map { AIPick(line: $0, kind: .subscription, sure: true) } + [AIPick(line: 4, kind: .tax, sure: true)], discarded: 0)
    }

    private func estado(_ aMano: Set<Int> = []) -> AIReviewState {
        var estado = AIReviewState()
        XCTAssertTrue(estado.apply(respuesta, rows: filas, existing: [], byHand: aMano))
        return estado
    }

    func testLoMarcadoAManoNoEntraEnNingunPago() {
        XCTAssertEqual(estado([2]).proposal?.lines, [1, 3, 4])
        var vacio = AIReviewState()
        XCTAssertFalse(vacio.apply(respuesta, rows: filas, existing: [], byHand: [1, 2, 3, 4]))
        XCTAssertNil(vacio.proposal)
    }

    func testUnaPeticionNuevaNoTocaLoQueHaCambiadoLaPersona() throws {
        var estado = estado()
        let musica = try XCTUnwrap(estado.proposal?.payments.first?.id)
        estado.change(musica) { $0.setKind(.recurring) }
        XCTAssertTrue(estado.apply(respuesta, rows: filas, existing: [], byHand: []))
        XCTAssertEqual(estado.proposal?.payments.count, 2)
        XCTAssertEqual(estado.proposal?.payments.first { $0.id == musica }?.kind, .recurring)
    }

    /// Cambiado uno, una petición nueva trae otra fila del mismo recibo: son dos pagos, cada uno con su id.
    func testOtraFilaDelMismoReciboYaCambiadoEsOtroPagoConSuId() throws {
        for (uno, otro) in [("SEGURO POLIZA 123", "SEGURO POLIZA 456"), ("MUSICA INVENTADA", "MUSICA INVENTADA")] {
            let filas = [fila(1, "2026-08-05", uno, -1000), fila(2, "2026-09-05", otro, -2000), fila(3, "2026-10-05", otro, -2000)]
            func contesta(_ lineas: [Int]) -> AIAnswer {
                AIAnswer(understood: true, picks: lineas.map { AIPick(line: $0, kind: .subscription, sure: true) }, discarded: 0)
            }
            var estado = AIReviewState(), revision = CSVRowReview()
            XCTAssertTrue(estado.apply(contesta([1]), rows: filas, existing: [], byHand: []))
            let tuyo = try XCTUnwrap(estado.proposal?.payments.first?.id)
            estado.change(tuyo) { $0.setRecurrence(Recurrence(every: 1, unit: .year)) }
            let editado = estado.proposal?.payments.first

            // Dos veces: volver a pedirlo no lo repite ni le cambia el id.
            var ids: [[String]] = []
            for _ in 0..<2 {
                XCTAssertTrue(estado.apply(contesta([1, 2]), rows: filas, existing: [], byHand: []))
                XCTAssertEqual(estado.proposal?.payments.map(\.lines), [[1], [2]], otro)
                ids.append(estado.proposal?.payments.map(\.id) ?? [])
            }
            XCTAssertEqual(ids[0], ids[1])
            XCTAssertEqual(Set(ids[0]).count, 2, otro)
            XCTAssertEqual(ids[0], [tuyo, "\(tuyo) #2"], "el formato de Android")

            // Cambiar, quitar y deshacer el nuevo no toca el tuyo.
            let nuevo = try XCTUnwrap(estado.proposal?.payments.last?.id)
            estado.change(nuevo) { $0.mark(false) }
            XCTAssertEqual(estado.proposal?.payments.map(\.isMarked), [true, false], otro)
            XCTAssertEqual(estado.proposal?.payments.first, editado)
            estado.remove(nuevo, &revision)
            XCTAssertEqual(estado.proposal?.payments, [editado].compactMap { $0 }, otro)
            estado.undoRemove(&revision, byHand: [], rows: filas)
            XCTAssertEqual(estado.proposal?.payments.map(\.lines), [[1], [2]], otro)

            // Con los dos ya de la persona, un tercero tampoco repite id.
            XCTAssertTrue(estado.apply(contesta([1, 2, 3]), rows: filas, existing: [], byHand: []))
            XCTAssertEqual(estado.proposal?.payments.map(\.lines), [[1], [2], [3]], otro)
            XCTAssertEqual(Set(estado.proposal?.payments.map(\.id) ?? []).count, 3, otro)
        }
    }

    /// El tuyo lleva ya la fila añadida y la pierde por marcarla a mano entre medias; esa fila vuelve y abre otro pago.
    func testUnPagoNuevoConLaFilaQueYaLlevaElIdDeOtroTampocoLoRepite() throws {
        let filas = (1...3).map { fila($0, "2026-0\($0)-05", "MUSICA INVENTADA", $0 == 1 ? -1000 : -2000) }
        func contesta(_ lineas: [Int]) -> AIAnswer {
            AIAnswer(understood: true, picks: lineas.map { AIPick(line: $0, kind: .subscription, sure: true) }, discarded: 0)
        }
        var estado = AIReviewState(), revision = CSVRowReview()
        XCTAssertTrue(estado.apply(contesta([1]), rows: filas, existing: [], byHand: []))
        let tuyo = try XCTUnwrap(estado.proposal?.payments.first?.id)
        estado.change(tuyo) { $0.setRecurrence(Recurrence(every: 1, unit: .year)) }
        XCTAssertTrue(estado.apply(contesta([2, 3]), rows: filas, existing: [], byHand: []))
        for pago in estado.proposal?.payments ?? [] { estado.change(pago.id) { $0.setRecurrence(Recurrence(every: 1, unit: .year)) } }
        estado.undoAll(&revision)
        estado.recover(&revision, byHand: [2], rows: filas)
        XCTAssertTrue(estado.apply(contesta([2]), rows: filas, existing: [], byHand: []))
        XCTAssertEqual(Set(estado.proposal?.payments.flatMap(\.lines) ?? []), [1, 2, 3])
        let ids = estado.proposal?.payments.map(\.id) ?? []
        XCTAssertEqual(Set(ids).count, ids.count, "\(ids)")
        XCTAssertTrue(ids.contains("\(tuyo) #2·3"), "el formato de Android: \(ids)")
    }

    func testDeshacerTodoDevuelveLaCategoriaSalvoLaCambiadaDespuesYRecuperarLaRepone() throws {
        var estado = estado(), revision = CSVRowReview()
        revision.categories[1] = casa
        let musica = try XCTUnwrap(estado.proposal?.payments.first?.id)
        estado.change(musica) { $0.setCategory(self.ocio, in: &revision) }
        XCTAssertEqual(revision.categories, [1: ocio, 2: ocio, 3: ocio])
        revision.categories[3] = .some(nil)
        estado.undoAll(&revision)
        XCTAssertNil(estado.proposal)
        XCTAssertEqual(revision.categories, [1: casa, 3: nil])
        estado.recover(&revision, byHand: [], rows: filas)
        XCTAssertEqual(revision.categories, [1: ocio, 2: ocio, 3: nil])
        XCTAssertNotNil(estado.proposal)
    }

    func testQuitarUnPagoYDeshacerloLoDejaEnSuSitioSinLasFilasMarcadasEntreMedias() throws {
        var estado = estado(), revision = CSVRowReview()
        let musica = try XCTUnwrap(estado.proposal?.payments.first?.id)
        estado.remove(musica, &revision)
        XCTAssertEqual(estado.proposal?.payments.count, 1)
        estado.undoRemove(&revision, byHand: [3], rows: filas)
        XCTAssertEqual(estado.proposal?.payments.first?.lines, [1, 2])
        XCTAssertNil(estado.removed)
    }

    func testAlImportarElPagoVaEnLaUltimaFilaQueEntraYNingunoSePierdeSinDecirlo() throws {
        let propuesta = try XCTUnwrap(estado().proposal)
        let tarjeta = CSVRowMark.creditCard(accountId: UUID())
        for marcas in [[:], [3: tarjeta], [1: tarjeta, 2: tarjeta, 3: tarjeta]] as [[Int: CSVRowMark]] {
            for existentes in [[], [RecurringSeries(householdId: hogar, name: "MUSICA INVENTADA", kind: .subscription, amount: Money(minor: 999),
                                                    startsOn: CalendarDay(iso: "2026-01-01")!)]] {
                let al = propuesta.onImport(rows: filas, marks: marcas)
                let plan = CSVImportPlan.make(rows: filas, marks: marcas, householdId: hogar, existing: existentes, payments: .init(lines: al.lines))
                let perdidos = propuesta.notCreated(al, rows: filas, plan: plan)
                XCTAssertEqual(propuesta.created.count, plan.newSeries.count + plan.skipped.count + perdidos.count)
            }
        }
        XCTAssertEqual(propuesta.onImport(rows: filas, marks: [3: tarjeta]).lines[2]?.recurrence, .monthly)
    }

    func testUnDudosoNoCreaNadaHastaAceptarloYSoloUnImpuestoPuedeSerDeUnaVez() {
        var pago = ProposedPayment(ProposalGroup(id: "x", kind: .tax, lines: [4], name: "TASA", amount: Money(minor: 4000), recurrence: nil,
                                                 recurrenceGuessed: true, existing: false, doubt: .lowConfidence, existingName: nil,
                                                 reason: ProposalReason(sameConcept: true, sameAmount: true, dayOfMonth: nil)))
        XCTAssertFalse(pago.isLooseTax)
        pago.accept()
        XCTAssertTrue(pago.isLooseTax)
        XCTAssertFalse(pago.isDoubtful)
        pago.setKind(.recurring)
        XCTAssertEqual(pago.recurrence, .monthly)
        pago.setRecurrence(nil)
        XCTAssertEqual(pago.recurrence, .monthly)
    }
}
