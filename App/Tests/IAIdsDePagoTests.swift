import XCTest
@testable import SaveTheMoney
import STMCore

/// Cada pago de la propuesta tiene un id que no se repite: los mismos casos que `IdsDePagoTest` de Android, con las dos claves. La
/// persona cambia un pago (Netflix de noviembre) y «Pedir otra cosa» trae otra fila del mismo recibo (la de diciembre). Datos inventados.
@MainActor
final class IAIdsDePagoTests: IACaso {
    private let noviembre: Set<Int> = [1], diciembre: Set<Int> = [2], spotify: Set<Int> = [151, 152]
    private let suscripciones: Set<Int> = [1, 2, 3, 4, 151, 152]
    private let anual = Recurrence(every: 1, unit: .year)

    /// Netflix (1 y 2) y Disney (3 y 4) van en la primera tanda; Spotify (151 y 152), en la segunda.
    private let filas: [CSVImportRow] = (1...152).map { linea in
        switch linea {
        case 1: IAMuestras.fila(1, "2026-11-17", "NETFLIX.COM 17/11", -1299)
        case 2: IAMuestras.fila(2, "2026-12-17", "NETFLIX.COM 17/12", -1299)
        case 3: IAMuestras.fila(3, "2026-11-17", "DISNEY PLUS 09/11", -1299)
        case 4: IAMuestras.fila(4, "2026-12-17", "DISNEY PLUS 09/12", -1299)
        case 151: IAMuestras.fila(151, "2026-11-17", "SPOTIFY 05/11", -1299)
        case 152: IAMuestras.fila(152, "2026-12-17", "SPOTIFY 05/12", -1299)
        default: IAMuestras.fila(linea, "2026-12-05", "Compra \(linea)", -1000 - linea)
        }
    }

    /// Una importación con una de las claves y lo que contesta la IA a cada tanda.
    @MainActor
    private struct Caso {
        let clave: AIModel.Source, servidor: ServidorIAFalso, ia: AIModel
        let peticion = AIRequestModel()
    }

    private func contesta(_ caso: Caso, _ tandas: [[Int]?]) async {
        await caso.servidor.pon(respuestas: tandas.map { $0.map { ServidorIAFalso.bien($0) } ?? ServidorIAFalso.error("ia_no_disponible") })
        await anthropic.pon(respuestas: tandas.map { $0.map { ServidorIAFalso.bien($0) } ?? "" })
    }

    private func pideTodo(_ caso: Caso, sigue: Bool = false) async {
        caso.ia.setPermission(true, for: caso.clave)
        caso.peticion.ask(caso.ia, with: caso.clave, rows: filas, existing: [], continuing: sigue, byHand: { [] })
        await espera { !caso.peticion.isThinking }
    }

    private func pago(_ caso: Caso, _ lineas: Set<Int>) throws -> ProposedPayment {
        try XCTUnwrap(caso.peticion.review.proposal?.payments.first { Set($0.lines) == lineas }, "\(caso.clave): no hay pago de \(lineas)")
    }

    private func sinIdsRepetidos(_ caso: Caso, _ motivo: String) {
        let ids = caso.peticion.review.proposal?.payments.map(\.id) ?? []
        XCTAssertEqual(ids.count, Set(ids).count, "\(caso.clave), \(motivo): \(ids)")
    }

    /// Pide la de noviembre, la pone anual y «Pedir otra cosa» con todas. `aMedias`: la tanda de Spotify no responde.
    private func cambiadoYOtraCosa(_ clave: AIModel.Source, aMedias: Bool = false) async throws -> Caso {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        anthropic = AnthropicFalso()
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso)
        let caso = Caso(clave: clave, servidor: servidor, ia: modelo(servidor))
        await abre(caso.ia, ana)
        caso.peticion.text = "Marca solo Netflix de noviembre"
        await contesta(caso, [[1], []])
        await pideTodo(caso)
        XCTAssertEqual(caso.peticion.review.proposal?.lines, noviembre, "\(clave)")
        caso.peticion.review.change(try pago(caso, noviembre).id) { $0.setRecurrence(self.anual) }

        caso.peticion.isAskingAgain = true
        caso.peticion.text = "Marca mis suscripciones"
        await contesta(caso, [[1, 2, 3, 4], aMedias ? nil : [151, 152]])
        await pideTodo(caso)
        XCTAssertEqual(caso.peticion.review.proposal?.lines, aMedias ? suscripciones.subtracting(spotify) : suscripciones, "\(clave)")
        _ = try pago(caso, diciembre)
        return caso
    }

    func testPedirOtraCosaTrasCambiarUnPagoNoRepiteIds() async throws {
        for clave in [AIModel.Source.shared, .own] {
            let caso = try await cambiadoYOtraCosa(clave)
            sinIdsRepetidos(caso, "tras pedir otra cosa")
            XCTAssertEqual(try pago(caso, noviembre).recurrence, anual)
            XCTAssertEqual(try pago(caso, diciembre).id, try pago(caso, noviembre).id + " #2")
        }
    }

    func testCambiarUnoNoCambiaElOtroDelMismoRecibo() async throws {
        for clave in [AIModel.Source.shared, .own] {
            for (uno, otro) in [(noviembre, diciembre), (diciembre, noviembre)] {
                let caso = try await cambiadoYOtraCosa(clave), antes = try pago(caso, otro)
                caso.peticion.review.change(try pago(caso, uno).id) { $0.mark(false) }
                XCTAssertFalse(try pago(caso, uno).isMarked, "\(clave), \(uno)")
                XCTAssertEqual(try pago(caso, otro), antes, "\(clave), \(uno)")
            }
        }
    }

    func testQuitarYRecuperarSoloTocaEsePago() async throws {
        for clave in [AIModel.Source.shared, .own] {
            for quitado in [noviembre, diciembre] {
                let caso = try await cambiadoYOtraCosa(clave), motivo = "\(clave), quitando \(quitado)"
                var revision = CSVRowReview()
                let antes = caso.peticion.review.proposal
                caso.peticion.review.remove(try pago(caso, quitado).id, &revision)
                XCTAssertEqual(caso.peticion.review.proposal?.lines, suscripciones.subtracting(quitado), motivo)
                caso.peticion.review.undoRemove(&revision, byHand: [], rows: filas)
                XCTAssertEqual(caso.peticion.review.proposal, antes, motivo)
                sinIdsRepetidos(caso, "tras recuperar")
            }
        }
    }

    /// «Reintentar» junta Spotify sin repetir ids, y los que había conservan el suyo. También si se para: lo mirado se junta igual.
    func testReintentarTrasPedirOtraCosaNoRepiteIds() async throws {
        for clave in [AIModel.Source.shared, .own] {
            let caso = try await cambiadoYOtraCosa(clave, aMedias: true)
            guard case .partial = caso.peticion.phase else { XCTFail("\(clave): no está a medias"); continue }
            sinIdsRepetidos(caso, "a medias")
            let antes = caso.peticion.review.proposal?.payments ?? []
            await contesta(caso, [[151, 152]])
            await pideTodo(caso, sigue: true)
            XCTAssertEqual(caso.peticion.review.proposal?.lines, suscripciones, "\(clave)")
            sinIdsRepetidos(caso, "tras reintentar")
            XCTAssertEqual(caso.peticion.review.proposal?.payments.filter { Set($0.lines).isDisjoint(with: spotify) }, antes, "\(clave)")
            var revision = CSVRowReview()
            caso.peticion.review.remove(try pago(caso, diciembre).id, &revision)
            XCTAssertEqual(caso.peticion.review.proposal?.lines, suscripciones.subtracting(diciembre), "\(clave)")
        }
    }

    func testDeshacerTodoYRecuperarNoRepiteIds() async throws {
        for clave in [AIModel.Source.shared, .own] {
            let caso = try await cambiadoYOtraCosa(clave), antes = caso.peticion.review.proposal
            var revision = CSVRowReview()
            caso.peticion.undoAll(&revision)
            caso.peticion.review.recover(&revision, byHand: [], rows: filas)
            XCTAssertEqual(caso.peticion.review.proposal, antes, "\(clave)")
            sinIdsRepetidos(caso, "tras recuperar todo")
            caso.peticion.undoAll(&revision)
            await contesta(caso, [[1, 2, 3, 4], [151, 152]])
            await pideTodo(caso)
            XCTAssertEqual(caso.peticion.review.proposal?.lines, suscripciones, "\(clave)")
            sinIdsRepetidos(caso, "tras deshacer todo y pedir")
        }
    }

    /// Cancelar a mitad de «Pedir otra cosa» junta lo mirado con lo de la persona: tampoco repite.
    func testCancelarAMitadNoRepiteIds() async throws {
        for clave in [AIModel.Source.shared, .own] {
            llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
            anthropic = AnthropicFalso()
            let espera = #","reintentar_en":40"#
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso)
            let caso = Caso(clave: clave, servidor: servidor, ia: modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }))
            await abre(caso.ia, ana)
            caso.peticion.text = "Marca solo Netflix de noviembre"
            await contesta(caso, [[1], []])
            await pideTodo(caso)
            caso.peticion.review.change(try pago(caso, noviembre).id) { $0.setRecurrence(self.anual) }
            await servidor.pon(respuestas: [ServidorIAFalso.bien([1, 2, 3, 4]), ServidorIAFalso.error("demasiadas_seguidas", espera)])
            await anthropic.pon(respuestas: [ServidorIAFalso.bien([1, 2, 3, 4])])
            // La cuarta tanda en total: la segunda de esta petición.
            let yaLlamadas = await anthropic.llamadas
            await anthropic.retiene(true, soloLa: yaLlamadas + 2)
            caso.peticion.isAskingAgain = true
            caso.peticion.text = "Marca mis suscripciones"
            caso.peticion.ask(caso.ia, with: clave, rows: filas, existing: [], byHand: { [] })
            await self.espera("\(clave)") {
                let suyas = clave == .own ? await self.anthropic.filas.count : await servidor.tandas
                return suyas == 4
            }
            caso.peticion.cancel()
            await self.espera("\(clave)") { !caso.peticion.isThinking }
            XCTAssertEqual(caso.peticion.review.proposal?.lines, [1, 2, 3, 4], "\(clave)")
            sinIdsRepetidos(caso, "tras cancelar")
        }
    }

    // MARK: La hoja de un pago

    /// La hoja no se busca por la fila: el pago puede cambiar de sección o irse con ella abierta. Vale igual en iPhone y Mac.
    func testLaHojaDeUnPagoVaEnElFormularioEnteroYNoEnSuFila() throws {
        let carpeta = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("Sources")
        let texto = try String(contentsOf: carpeta.appendingPathComponent("AIImportSection.swift"), encoding: .utf8)
        let hojas = try XCTUnwrap(texto.range(of: "struct AIRequestSheets")), botones = try XCTUnwrap(texto.range(of: "struct AIButtons"))
        XCTAssertFalse(texto[..<hojas.lowerBound].contains(".sheet("), "ninguna hoja cuelga de una fila")
        XCTAssertTrue(texto[hojas.lowerBound..<botones.lowerBound].contains(".sheet(item: $request.opened)"))
    }
}
