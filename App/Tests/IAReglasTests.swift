import XCTest
import SwiftUI
@testable import SaveTheMoney
import STMCore

/// Las reglas que dejó la revisión de Android (ORC-550), que valen igual en iPhone y Mac. Datos inventados.
@MainActor
final class IAReglasTests: IACaso {
    // MARK: A: el permiso se mira donde se manda

    func testSinPermisoNoSaleNadaAunqueLaPantallaLoPida() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana))
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso), ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        for clave in [AIModel.Source.shared, .own] {
            pide(peticion, ia, clave, permiso: false)
            await espera { !peticion.isThinking }
            XCTAssertEqual(peticion.phase, .idle)
        }
        let tandas = await servidor.tandas, llamadas = await anthropic.llamadas
        XCTAssertEqual(tandas, 0)
        XCTAssertEqual(llamadas, 0)
        pide(peticion, ia, permiso: true)
        await espera { !peticion.isThinking }
        let ahora = await servidor.tandas
        XCTAssertEqual(ahora, 1)
    }

    func testQuitarElPermisoCortaLoQueFalta() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso), ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        await servidor.retiene(true)
        pide(peticion, ia, filas: largo)
        await espera { await servidor.tandas == 1 }
        ia.setPermission(false, for: .shared)
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 1)
    }

    // MARK: B: ninguna tanda sale con la sesión de otra cuenta

    func testAlCambiarDeCuentaNoSaleOtraTandaNiTrasLaEspera() async {
        for esperando in [true, false] {
            for aProposito in [true, false] {
                let caso = "esperando: \(esperando), a propósito: \(aProposito)"
                let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso,
                                               respuestas: esperando ? [ServidorIAFalso.error("demasiadas_seguidas", #","reintentar_en":40"#)] : [])
                let ia = modelo(servidor, sleep: { _ in try await Task.sleep(for: .milliseconds(80)) }), peticion = AIRequestModel()
                await abre(ia, ana)
                if !esperando { await servidor.retiene(true) }
                pide(peticion, ia, filas: largo)
                await espera(caso) { await servidor.tandas == 1 }
                if aProposito { ia.signOut() } else { ia.sessionEnded() }
                await servidor.pon(sesion: "luis")
                await abre(ia, luis)
                await servidor.retiene(false)
                try? await Task.sleep(for: .milliseconds(200))
                let sesiones = await servidor.sesiones
                XCTAssertEqual(sesiones, ["ana"], caso)
                XCTAssertFalse(peticion.isThinking, caso)
            }
        }
    }

    func testCerrarSesionCortaAntesDeCerrarla() async throws {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso)
        let session = try await sesion(IAMuestras.servicios(servidor, anthropic, llaves: llaves), alta: "ana"), peticion = AIRequestModel()
        await session.ai.lee()
        await servidor.retiene(true)
        pide(peticion, session.ai, filas: largo)
        await espera { await servidor.tandas == 1 }
        // Como lo hace `signOut` antes de esperar al servidor: la cuenta sigue abierta y ya no sale nada.
        session.ai.cut()
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 1)
        let codigo = try fuente("SessionModel.swift"), corta = try XCTUnwrap(codigo.range(of: "ai.cut()")).lowerBound
        XCTAssertLessThan(corta, try XCTUnwrap(codigo.range(of: "try await services.auth.signOut()\n        } catch {\n            signOutError")).lowerBound)
    }

    // MARK: C: la clave propia y su permiso no se heredan

    func testSiElServidorRechazaLaSesionLaClaveEsSoloDeQuienVuelve() async throws {
        let servicios = IAMuestras.servicios(ServidorIAFalso(estado: .unauthorized), anthropic, llaves: llaves)
        let session = try await sesion(servicios, alta: "ana"), cuenta = try XCTUnwrap(session.ai.account)
        session.ai.signOut()
        _ = llaves.save(IAMuestras.clave(cuenta, permiso: true))

        try await rechaza(session)
        XCTAssertNil(session.ai.ownKey)
        XCTAssertFalse(session.ai.hasPermission(.own))
        try await session.signIn(username: "ana", password: contrasena)
        XCTAssertEqual(session.ai.ownKey?.ending, "k7Qm", "vuelve la misma: la conserva")
        XCTAssertTrue(session.ai.hasPermission(.own))

        try await rechaza(session)
        try await session.signUp(SignUpForm(username: "luis", password: contrasena, passwordConfirmation: contrasena))
        XCTAssertNil(session.ai.ownKey, "entra otra: no la hereda")
        XCTAssertFalse(session.ai.hasPermission(.own))
        XCTAssertNil(llaves.load())
    }

    // MARK: D: «Usar mi clave» vale para esta importación

    func testUsarMiClaveTrasUnAvisoNoCambiaLoElegidoEnAjustes() async throws {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        for codigo in ["limite_persona", "limite_total", "ia_desactivada"] {
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.error(codigo)])
            let ia = modelo(servidor), peticion = AIRequestModel()
            await abre(ia, ana)
            ia.choose(.shared)
            pide(peticion, ia)
            await espera { !peticion.isThinking }
            peticion.useOwnKey()
            XCTAssertEqual(peticion.source(ia), .own, codigo)
            pide(peticion, ia, .own)
            await espera { !peticion.isThinking }
            XCTAssertEqual(ia.chosen, .shared, codigo)
            XCTAssertEqual(ia.source, .shared, codigo)
            XCTAssertEqual(AIRequestModel().source(ia), .shared, "otra importación")
            peticion.newFile()
            XCTAssertEqual(peticion.source(ia), .shared, "otro archivo en la misma pantalla")
            // Y al volver a abrir la app.
            let otra = modelo(servidor)
            await abre(otra, ana)
            XCTAssertEqual(otra.chosen, .shared, codigo)
        }
        let llamadas = await anthropic.llamadas
        XCTAssertEqual(llamadas, 3)
        // La pantalla de importar tampoco elige por su cuenta: eso solo se hace en Ajustes.
        XCTAssertFalse(try fuente("AIImportSection.swift").contains("choose("))
    }

    // MARK: E: «Reintentar» sigue por donde se quedó

    func testReintentarMandaSoloLoQueFaltaYPedirOtraCosaTodo() async throws {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2]), ServidorIAFalso.error("ia_no_disponible")])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.retry]))

        // Falla otra vez: la propuesta y su aviso siguen ahí.
        await servidor.pon(respuestas: [ServidorIAFalso.error("ia_no_disponible")])
        pide(peticion, ia, filas: largo, sigue: true)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.retry]))
        XCTAssertEqual(peticion.review.proposal?.lines, [1, 2])

        // Lo que se quita entre medias no vuelve.
        let quitado = try XCTUnwrap(peticion.review.proposal?.payments.first { $0.lines.contains(1) }), quitadas = Set(quitado.lines)
        var revision = CSVRowReview()
        peticion.review.remove(quitado.id, &revision)
        await servidor.pon(respuestas: [ServidorIAFalso.bien([160]), ServidorIAFalso.bien([310])])
        pide(peticion, ia, filas: largo, sigue: true)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .idle)
        XCTAssertEqual(peticion.review.proposal?.lines, Set([1, 2, 160, 310]).subtracting(quitadas))

        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        let filas = await servidor.filas.map { "\($0.first ?? 0)-\($0.last ?? 0)" }
        XCTAssertEqual(filas, ["1-150", "151-300", "151-300", "151-300", "301-320", "1-150", "151-300", "301-320"])
    }

    func testReintentarTrasUnaPeticionNuevaQueFallaEnteraLoMandaTodo() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("ia_no_disponible")])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        // La misma petición otra vez, entera, que no llega a mirar nada.
        peticion.isAskingAgain = true
        await servidor.pon(respuestas: [ServidorIAFalso.error("ia_no_disponible")])
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .failed(.shared(.unavailable)))
        pide(peticion, ia, filas: largo, sigue: true)
        await espera { !peticion.isThinking }
        let primeras = await servidor.filas.map { $0.first ?? 0 }
        XCTAssertEqual(primeras, [1, 151, 1, 1, 151, 301])
    }

    // MARK: Los seis fallos de la revisión independiente (ORC-550)

    private func rangos(_ servidor: ServidorIAFalso) async -> [String] { await servidor.filas.map { "\($0.first ?? 0)-\($0.last ?? 0)" } }

    func testDeshacerTodoConLaIAPensandoLaCortaYLaPropuestaNoVuelve() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("ia_no_disponible"),
                                                                                  ServidorIAFalso.bien([151])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        await servidor.retiene(true)
        pide(peticion, ia, filas: largo, sigue: true)
        await espera { await servidor.tandas == 3 }
        var revision = CSVRowReview()
        peticion.undoAll(&revision)
        XCTAssertEqual(peticion.phase, .idle)
        await servidor.retiene(false)
        try? await Task.sleep(for: .milliseconds(200))
        var filas = await rangos(servidor)
        XCTAssertEqual(filas, ["1-150", "151-300", "151-300"], "no sale otra tanda")
        XCTAssertNil(peticion.review.proposal, "la propuesta deshecha no vuelve sola")
        XCTAssertEqual(peticion.phase, .idle)

        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        filas = await rangos(servidor)
        XCTAssertEqual(filas.dropFirst(3), ["1-150", "151-300", "301-320"])
    }

    /// La primera tanda no encaja con nada y la segunda llega al límite: no hay propuesta, solo el aviso.
    func testPonerLaClaveDesdeElAvisoSiguePorLoQueFalta() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([]), ServidorIAFalso.error("limite_persona")])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        let aviso = peticion.phase
        guard case .failed(.shared(.personLimit)) = aviso else { return XCTFail("\(aviso)") }
        let guardada = await ia.saveKey(IAMuestras.clave(ana).key)
        XCTAssertEqual(guardada, .saved)
        peticion.keyChanged()
        XCTAssertEqual(peticion.phase, aviso, "su botón ya es «Usar mi clave»")
        let antes = await anthropic.llamadas
        pide(peticion, ia, .own, filas: largo, sigue: true)
        await espera { !peticion.isThinking }
        let llamadas = await anthropic.llamadas
        XCTAssertEqual(llamadas - antes, 2, "151-300 y 301-320, no 1-150")
        XCTAssertEqual(peticion.phase, .noMatch)
    }

    func testConDosFallosDistintosMandaElQueImpideSeguir() async {
        for (codigo, accion) in [("limite_persona", AINoticeText.Action.useOwnKey), ("limite_total", .useOwnKey), ("ia_desactivada", .useOwnKey),
                                 ("sin_autorizar", .putKey)] {
            for conPropuesta in [true, false] {
                let caso = "\(codigo), con propuesta: \(conPropuesta)"
                let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: (conPropuesta ? [ServidorIAFalso.bien([1])] : [])
                    + [ServidorIAFalso.error("respuesta_ilegible"), ServidorIAFalso.error(codigo)])
                let ia = modelo(servidor), peticion = AIRequestModel()
                await abre(ia, ana)
                pide(peticion, ia, filas: largo)
                await espera(caso) { !peticion.isThinking }
                if conPropuesta {
                    XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [accion]), caso)
                } else if case .failed(let problema) = peticion.phase {
                    XCTAssertEqual(AINoticeText(problema).actions, [accion], caso)
                } else {
                    XCTFail(caso)
                }
            }
        }
    }

    func testCerrarSesionSinHaberCargadoElPerfilBorraLoDeLaCuenta() async throws {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso), servicios = IAMuestras.servicios(servidor, anthropic, llaves: llaves)
        let primera = try await sesion(servicios, alta: "ana"), cuenta = try XCTUnwrap(primera.ai.account)
        await primera.ai.lee()
        primera.ai.setPermission(true, for: .shared)
        primera.ai.choose(.shared)
        XCTAssertTrue(primera.ai.hadAccess)

        // Se abre la app sin conexión: la sesión sigue, el perfil no se carga y se cierra desde ahí.
        let sinRed = SessionModel(services: servicios, defaults: defaults, colorStore: MemoryColorPairStore())
        XCTAssertNil(sinRed.ai.account)
        await sinRed.signOut()

        await servidor.pon(estado: nil)
        let otraVez = modelo(servidor)
        await abre(otraVez, cuenta)
        XCTAssertFalse(otraVez.hasPermission(.shared))
        XCTAssertNil(otraVez.chosen)
        XCTAssertFalse(otraVez.hadAccess)
    }

    func testReintentarRepiteLoQueSePidioAunqueElCampoEsteVacio() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("ia_no_disponible"),
                                                                                  ServidorIAFalso.bien([151])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        XCTAssertFalse(peticion.canAsk(continuing: true), "nada escrito ni pedido")
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        peticion.isAskingAgain = true
        peticion.text = ""
        XCTAssertFalse(peticion.canSend)
        XCTAssertTrue(peticion.canAsk(continuing: true))
        peticion.ask(ia, with: .shared, rows: largo, existing: [], continuing: true, byHand: { [] })
        await espera { !peticion.isThinking }
        let filas = await rangos(servidor)
        XCTAssertEqual(filas, ["1-150", "151-300", "151-300", "301-320"])
        XCTAssertEqual(peticion.review.proposal?.lines, [1, 151])
        XCTAssertEqual(peticion.text, "")
    }

    func testCambiarLaClavePropiaCortaLoQueSePideConLaDeAntes() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        let ia = modelo(ServidorIAFalso(estado: .unauthorized))
        await abre(ia, ana)
        for (clave, tandas) in [("otra-clave-inventada", 1), ("otra-clave-inventada", 3)] {
            // La segunda vuelta guarda la misma («Volver a comprobar»): no hay nada que cortar.
            let peticion = AIRequestModel(), antes = await anthropic.llamadas
            await anthropic.retiene(true, soloLa: antes + 1)
            pide(peticion, ia, .own, filas: largo)
            await espera { await anthropic.llamadas == antes + 1 }
            let guardada = await ia.saveKey(clave)
            XCTAssertEqual(guardada, .saved)
            await anthropic.retiene(false)
            await espera { !peticion.isThinking }
            let llamadas = await anthropic.llamadas
            XCTAssertEqual(llamadas - antes - 1, tandas, "sin contar la que comprueba la clave")
        }
    }

    /// Con las dos claves: lo mirado se queda, y «Reintentar» manda solo lo que falta.
    func testCancelarAMitadConservaLoMiradoConLasDosClaves() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        let texto = #"{\"entendida\":true,\"filas\":[{\"fila\":1,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}]}"#
        await anthropic.pon(estado: 200, cuerpo: #"{"stop_reason":"end_turn","content":[{"type":"text","text":"\#(texto)"}]}"#)
        for clave in [AIModel.Source.shared, .own] {
            let caso = "\(clave)"
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]),
                                                                                      ServidorIAFalso.error("demasiadas_seguidas", #","reintentar_en":40"#)])
            let ia = modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }), peticion = AIRequestModel()
            await abre(ia, ana)
            await anthropic.retiene(true, soloLa: 2)
            pide(peticion, ia, clave, filas: largo)
            await espera(caso) {
                let suyas = clave == .own ? await self.anthropic.filas.count : await servidor.tandas
                return suyas == 2
            }
            peticion.cancel()
            await espera(caso) { !peticion.isThinking }
            XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.retry]), caso)
            XCTAssertEqual(peticion.review.proposal?.lines, [1], caso)
            await anthropic.retiene(false)
            pide(peticion, ia, clave, filas: largo, sigue: true)
            await espera(caso) { !peticion.isThinking }
            let filas = clave == .own ? await anthropic.filas.map { "\($0.first ?? 0)-\($0.last ?? 0)" } : await rangos(servidor)
            XCTAssertEqual(filas, ["1-150", "151-300", "151-300", "301-320"], caso)
            XCTAssertEqual(peticion.review.proposal?.lines, [1], caso)
        }
    }

    private struct Parada {
        let servidor: ServidorIAFalso, ia: AIModel, peticion: AIRequestModel
    }

    /// Lo mirado no trae ningún pago: se vuelve a lo escrito, y al pedir lo mismo no se paga otra vez.
    private func paradaSinPagos(_ clave: AIModel.Source) async -> Parada {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        anthropic = AnthropicFalso()
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([]),
                                                                                  ServidorIAFalso.error("demasiadas_seguidas", #","reintentar_en":40"#)])
        let ia = modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }), peticion = AIRequestModel()
        await abre(ia, ana)
        await anthropic.retiene(true, soloLa: 2)
        pide(peticion, ia, clave, filas: largo)
        await espera { await self.mandadas(clave, servidor).count == 2 }
        peticion.cancel()
        await espera { !peticion.isThinking }
        await anthropic.retiene(false)
        XCTAssertEqual(peticion.phase, .idle)
        XCTAssertEqual(peticion.text, "Marca mis suscripciones")
        return Parada(servidor: servidor, ia: ia, peticion: peticion)
    }

    private func mandadas(_ clave: AIModel.Source, _ servidor: ServidorIAFalso) async -> [String] {
        clave == .own ? await anthropic.filas.map { "\($0.first ?? 0)-\($0.last ?? 0)" } : await rangos(servidor)
    }

    func testParadaSinNingunPagoNoVuelveAPagarLoMirado() async {
        for clave in [AIModel.Source.shared, .own] {
            let parada = await paradaSinPagos(clave), servidor = parada.servidor, ia = parada.ia, peticion = parada.peticion
            pide(peticion, ia, clave, filas: largo)
            await espera { !peticion.isThinking }
            var filas = await mandadas(clave, servidor)
            XCTAssertEqual(filas, ["1-150", "151-300", "151-300", "301-320"], "\(clave)")
            XCTAssertEqual(peticion.phase, .noMatch, "\(clave)")
            // Acabada, pedir lo mismo lo manda todo.
            pide(peticion, ia, clave, filas: largo)
            await espera { !peticion.isThinking }
            filas = await mandadas(clave, servidor)
            XCTAssertEqual(filas.dropFirst(4), ["1-150", "151-300", "301-320"], "\(clave)")
        }
    }

    func testLoMiradoDeUnaParadaNoValeSiCambiaAlgo() async {
        var revision = CSVRowReview()
        let todo = ["1-150", "151-300", "301-320"]
        for cambio in ["texto", "filas", "deshacer", "archivo", "columnas", "clave", "cuenta"] {
            let parada = await paradaSinPagos(.shared), servidor = parada.servidor, ia = parada.ia, peticion = parada.peticion
            var filas = largo, clave = AIModel.Source.shared, esperadas = todo
            switch cambio {
            case "filas": (filas, esperadas) = (Array(largo.dropLast()), ["1-150", "151-300", "301-319"])
            case "deshacer": peticion.undoAll(&revision)
            case "archivo": peticion.newFile()
            case "columnas": peticion.otherRows()
            case "clave": clave = .own
            case "cuenta":
                ia.signOut()
                await abre(ia, luis)
            default: break
            }
            ia.setPermission(true, for: clave)
            peticion.text = cambio == "texto" ? "Busca los impuestos" : "Marca mis suscripciones"
            peticion.ask(ia, with: clave, rows: filas, existing: [], byHand: { [] })
            await espera(cambio) { !peticion.isThinking }
            let salen = await mandadas(clave, servidor)
            XCTAssertEqual(Array(salen.suffix(3)), esperadas, cambio)
            XCTAssertEqual(salen.count, clave == .own ? 3 : 5, cambio)
        }
    }

    /// Una petición nueva parada sin pagos no toca la propuesta de antes, ni con qué seguir en ella.
    func testUnaParadaSinPagosNoTocaLaPropuestaDeAntes() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("ia_no_disponible"),
                                                                                  ServidorIAFalso.bien([]), ServidorIAFalso.error("demasiadas_seguidas")])
        let ia = modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        // «Pedir otra cosa» con el mismo texto lo manda todo.
        peticion.isAskingAgain = true
        pide(peticion, ia, filas: largo)
        await espera { await servidor.tandas == 4 }
        peticion.cancel()
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.retry]))
        XCTAssertEqual(peticion.review.proposal?.lines, [1])
        await servidor.pon(respuestas: [ServidorIAFalso.bien([151])])
        pide(peticion, ia, filas: largo, sigue: true)
        await espera { !peticion.isThinking }
        let filas = await rangos(servidor)
        XCTAssertEqual(filas, ["1-150", "151-300", "1-150", "151-300", "151-300", "301-320"])
        XCTAssertEqual(peticion.review.proposal?.lines, [1, 151])
    }

    /// Enviar, parar, otra, parar y otra, con la primera aún en vuelo: la tercera espera, aunque la segunda se parara esperando.
    func testLaTerceraNoSaleMientrasLaPrimeraSigaEnVuelo() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2, 3]), ServidorIAFalso.bien([6])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        await servidor.pon(sorda: true)
        await servidor.retiene(true)
        pide(peticion, ia)
        await espera { await servidor.tandas == 1 }
        // Con «Parar» sigue pensando hasta que se suelta: no deja pedir otra. Con las demás acciones, sí.
        peticion.cancel()
        XCTAssertFalse(peticion.canAsk(continuing: true))
        for _ in 1...2 {
            peticion.stop()
            pide(peticion, ia)
            try? await Task.sleep(for: .milliseconds(100))
            let tandas = await servidor.tandas
            XCTAssertEqual(tandas, 1)
        }
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 2, "la segunda no llega a salir")
        XCTAssertEqual(peticion.review.proposal?.lines, [6])
    }

    func testUnaPeticionNuevaEsperaAQueLaCortadaSeSuelte() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2, 3]), ServidorIAFalso.bien([6])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        await servidor.pon(sorda: true)
        await servidor.retiene(true)
        pide(peticion, ia)
        await espera { await servidor.tandas == 1 }
        var revision = CSVRowReview()
        peticion.undoAll(&revision)
        pide(peticion, ia)
        try? await Task.sleep(for: .milliseconds(200))
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 1, "dos en marcha")
        XCTAssertTrue(peticion.isThinking)
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.review.proposal?.lines, [6], "lo que llega tarde no cuenta")
    }

    func testConPropuestaAMediasSoloFaltaReintentarSiHaceFaltaOtraClave() async {
        for (codigo, accion) in [("ia_rechaza", AINoticeText.Action.retry), ("respuesta_ilegible", .retry), ("ia_no_disponible", .retry), ("sin_sesion", .retry),
                                 ("limite_persona", .useOwnKey), ("limite_total", .useOwnKey), ("ia_desactivada", .useOwnKey), ("sin_autorizar", .putKey)] {
            let respuestas = [ServidorIAFalso.bien([1])] + Array(repeating: ServidorIAFalso.error(codigo), count: 2)
            let ia = modelo(ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: respuestas)), peticion = AIRequestModel()
            await abre(ia, ana)
            pide(peticion, ia, filas: largo)
            await espera(codigo) { !peticion.isThinking }
            XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [accion]), codigo)
        }
    }

    /// Una cortada que no se suelta y otra detrás, esperándola: lo que corta a la primera corta también a la que espera.
    func testLoQueEsperaSuTurnoNoSaleSiSeCortaMientras() async {
        for cambio in ["cerrar sesión", "otra cuenta", "sesión caducada", "permiso", "permiso de la propia", "quitar la clave", "cambiar la clave", "nada"] {
            llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
            anthropic = AnthropicFalso()
            defaults.set(true, forKey: "stm.ia.permiso.\(luis.uuidString)")
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso), ia = modelo(servidor), peticion = AIRequestModel()
            await abre(ia, ana)
            await servidor.pon(sorda: true)
            await servidor.retiene(true)
            pide(peticion, ia, filas: largo)
            await espera(cambio) { await servidor.tandas == 1 }
            peticion.stop()
            pide(peticion, ia, cambio.contains("clave") || cambio.contains("propia") ? .own : .shared, filas: largo)
            switch cambio {
            case "cerrar sesión": ia.signOut()
            case "otra cuenta", "sesión caducada":
                if cambio == "otra cuenta" { ia.signOut() } else { ia.sessionEnded() }
                await servidor.pon(sesion: "luis")
                await abre(ia, luis)
                XCTAssertTrue(ia.hasPermission(.shared), "el suyo, de antes")
            case "permiso", "permiso de la propia":
                let clave = cambio == "permiso" ? AIModel.Source.shared : .own
                ia.setPermission(false, for: clave)
                // Aunque lo vuelva a dar: lo de antes no sale.
                ia.setPermission(true, for: clave)
            case "quitar la clave": ia.removeKey()
            case "cambiar la clave":
                let guardada = await ia.saveKey("otra-clave-inventada")
                XCTAssertEqual(guardada, .saved)
            default: break
            }
            await servidor.retiene(false)
            await espera(cambio) { !peticion.isThinking }
            let sesiones = await servidor.sesiones, propias = await anthropic.filas.count
            XCTAssertEqual(sesiones, Array(repeating: "ana", count: cambio == "nada" ? 4 : 1), cambio)
            XCTAssertEqual(propias, 0, cambio)
            XCTAssertEqual(peticion.phase, cambio == "nada" ? .noMatch : .idle, cambio)
        }
    }

    /// Con la propuesta de una a la vista, otra se queda a medias sin pagos. Lo que se quite de la primera no es de la segunda.
    func testQuitarUnPagoDeOtraPeticionNoDescartaSuFila() async throws {
        for parada in [true, false] {
            let corte = parada ? ServidorIAFalso.error("demasiadas_seguidas", #","reintentar_en":40"#) : ServidorIAFalso.error("ia_no_disponible")
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.bien([155]),
                                                                                      ServidorIAFalso.bien([]), ServidorIAFalso.bien([]), corte])
            let ia = modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }), peticion = AIRequestModel()
            await abre(ia, ana)
            pide(peticion, ia, filas: largo)
            await espera { !peticion.isThinking }
            XCTAssertEqual(peticion.review.proposal?.lines, [1, 155])

            peticion.isAskingAgain = true
            peticion.text = "Busca los impuestos"
            peticion.ask(ia, with: .shared, rows: largo, existing: [], byHand: { [] })
            await espera { await servidor.tandas == 5 }
            if parada { peticion.cancel() }
            await espera { !peticion.isThinking }

            let pago = try XCTUnwrap(peticion.review.proposal?.payments.first { $0.lines.contains(155) })
            var revision = CSVRowReview()
            peticion.review.remove(pago.id, &revision)
            await servidor.pon(respuestas: [ServidorIAFalso.bien([155], tipo: "impuesto")])
            peticion.ask(ia, with: .shared, rows: largo, existing: [], continuing: !parada, byHand: { [] })
            await espera { !peticion.isThinking }
            let filas = await rangos(servidor)
            XCTAssertEqual(filas.suffix(2), ["151-300", "301-320"], "parada: \(parada)")
            XCTAssertEqual(peticion.phase, .idle, "parada: \(parada)")
            XCTAssertEqual(peticion.review.proposal?.lines.contains(155), true, "parada: \(parada)")
        }
    }

    /// Quitar un pago, un reintento sin ninguno y otro con uno nuevo. Lo recuperado con «Deshacer» sigue; lo que no, no vuelve.
    func testLoRecuperadoConDeshacerSigueTrasReintentarYLoQuitadoNo() async throws {
        let corte = ServidorIAFalso.error("ia_no_disponible")
        for recupera in [true, false] {
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), corte])
            let ia = modelo(servidor), peticion = AIRequestModel()
            func reintenta(_ respuestas: [String]) async {
                await servidor.pon(respuestas: respuestas)
                peticion.ask(ia, with: .shared, rows: largo, existing: [], continuing: true, byHand: { [] })
                await espera { !peticion.isThinking }
            }
            await abre(ia, ana)
            pide(peticion, ia, filas: largo)
            await espera { !peticion.isThinking }

            let pago = try XCTUnwrap(peticion.review.proposal?.payments.first)
            var revision = CSVRowReview()
            peticion.review.remove(pago.id, &revision)
            await reintenta([ServidorIAFalso.bien([]), corte])
            XCTAssertNil(peticion.review.proposal, "recupera: \(recupera)")
            if recupera { peticion.review.undoRemove(&revision, byHand: [], rows: largo) }
            await reintenta([ServidorIAFalso.bien([302])])
            XCTAssertEqual(peticion.review.proposal?.lines, recupera ? [1, 302] : [302])
            XCTAssertEqual(peticion.phase, .idle, "recupera: \(recupera)")
        }
    }

    /// Lo quitado tampoco vuelve si entre medias ha entrado otro pago.
    func testLoQuitadoNoVuelveTrasDosReintentosConPagos() async throws {
        let corte = ServidorIAFalso.error("ia_no_disponible")
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), corte])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        let pago = try XCTUnwrap(peticion.review.proposal?.payments.first)
        var revision = CSVRowReview()
        peticion.review.remove(pago.id, &revision)
        for (respuestas, quedan) in [([ServidorIAFalso.bien([155]), corte], [155]), ([ServidorIAFalso.bien([302])], [155, 302])] as [([String], Set<Int>)] {
            await servidor.pon(respuestas: respuestas)
            peticion.ask(ia, with: .shared, rows: largo, existing: [], continuing: true, byHand: { [] })
            await espera { !peticion.isThinking }
            XCTAssertEqual(peticion.review.proposal?.lines, quedan)
        }
    }

    // MARK: Lo que se sabía del acceso, si ahora no se puede leer

    func testLoUltimoQueSeLeyoDelAccesoVaConLaCuenta() async {
        let servidor = ServidorIAFalso(), ia = modelo(servidor)
        await abre(ia, ana)
        XCTAssertFalse(ia.hadAccess, "nunca leído")
        await servidor.pon(estado: IAMuestras.conAcceso)
        await ia.lee()
        await servidor.pon(estado: nil)
        XCTAssertTrue(ia.hadAccess, "leído con acceso")
        let otraVez = modelo(servidor)
        await abre(otraVez, ana)
        XCTAssertNil(otraVez.status)
        XCTAssertTrue(otraVez.hadAccess, "al volver a abrir la app")
        otraVez.sessionEnded()
        await abre(otraVez, luis)
        XCTAssertFalse(otraVez.hadAccess, "otra cuenta no lo hereda")
        await abre(otraVez, ana)
        XCTAssertTrue(otraVez.hadAccess, "vuelve la de antes")
        await servidor.pon(estado: .unauthorized)
        await otraVez.lee()
        await servidor.pon(estado: nil)
        let despues = modelo(servidor)
        await abre(despues, ana)
        XCTAssertFalse(despues.hadAccess, "la última vez ya no lo tenía")
    }

    func testSinAccesoElAvisoCambiaSiHayClaveGuardada() {
        let problema = AIProblem.shared(.notAuthorized)
        XCTAssertEqual(AINoticeText(problema, hasOwnKey: true).detail, "Puedes usar tu clave o seguir a mano.")
        XCTAssertEqual(AINoticeText(problema, hasOwnKey: false).detail, "Para seguir usándola, pon tu propia clave. También puedes seguir a mano.")
    }

    // MARK: G: un 5xx sin JSON

    func testUn5xxSinJSONDiceQueLaIANoRespondeConReintentar() {
        for (estado, cuerpo) in [(502, "<html><body>Bad gateway</body></html>"), (500, "")] {
            let aviso = aviso(estado, cuerpo)
            XCTAssertEqual(aviso?.title, "La IA no responde", "\(estado)")
            XCTAssertEqual(aviso?.actions, [.retry], "\(estado)")
        }
    }

    // MARK: H: doble pulsación

    func testDoblePulsacionEnElInterruptorYEnQuitarEsUnaSolaLlamada() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.dueno, panel: IAMuestras.panel), ia = modelo(servidor), persona = UUID()
        await abre(ia, ana)
        await ia.loadPanel()
        await servidor.retiene(true)
        // En un interruptor, la segunda pulsación pide lo contrario.
        let pulsaciones = [false, true].map { activa in Task { _ = await ia.setActive(activa) } }
        await espera { await !servidor.cambios.isEmpty }
        try? await Task.sleep(for: .milliseconds(50))
        var cambios = await servidor.cambios
        XCTAssertEqual(cambios, ["activa false"])
        let quitar = [1, 2].map { _ in Task { try? await ia.revoke(persona) } }
        await espera { await servidor.cambios.count >= 2 }
        try? await Task.sleep(for: .milliseconds(50))
        await servidor.retiene(false)
        for tarea in pulsaciones { await tarea.value }
        for tarea in quitar { _ = await tarea.value }
        cambios = await servidor.cambios
        XCTAssertEqual(cambios, ["activa false", "quitar"])
    }

    // MARK: I: el vector que comparte con Android, en lo que es de la app

    private static func vector(_ parte: String) throws -> [[String: Any]] {
        let raiz = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let datos = try Data(contentsOf: raiz.appendingPathComponent("testdata/vectors/ia_compartida.json"))
        return try XCTUnwrap((JSONSerialization.jsonObject(with: datos) as? [String: Any])?[parte] as? [[String: Any]])
    }

    func testVectorElAvisoDeCadaError() throws {
        let titulos = ["sesion_caducada": "Tu sesión ha caducado", "sin_acceso": "Ya no tienes acceso a la IA", "apagada": "La IA está apagada por ahora",
                       "limite_persona": "Has llegado a tu límite de este mes", "queda_poco": "Te quedan 0,03\u{A0}$ y esta petición puede costar más",
                       "limite_total": "La IA ha llegado a su límite de este mes", "no_responde": "La IA no responde", "no_ha_salido": "No ha salido bien"]
        for caso in try Self.vector("errores") {
            let nombre = try XCTUnwrap(caso["caso"] as? String)
            let aviso = aviso(try XCTUnwrap(caso["http"] as? Int), try XCTUnwrap(caso["cuerpo"] as? String))
            XCTAssertEqual(aviso?.title, titulos[try XCTUnwrap(caso["aviso"] as? String)], nombre)
        }
    }

    func testVectorLosDolares() throws {
        for caso in try Self.vector("dolares") {
            let centimos = try XCTUnwrap(caso["centimos"] as? Int), corto = caso["sin_centimos_si_enteros"] as? Bool == true
            let texto = corto ? Dollars.short(centimos) : Dollars.text(centimos)
            XCTAssertTrue(texto.contains("\u{A0}"))
            XCTAssertEqual(texto.replacingOccurrences(of: "\u{A0}", with: " "), caso["texto"] as? String)
            XCTAssertEqual(corto ? Dollars.spokenShort(centimos) : Dollars.spoken(centimos), caso["leido"] as? String)
        }
    }

    // MARK: Ayudas

    private let contrasena = "contrasena-de-prueba"

    private func aviso(_ estado: Int, _ cuerpo: String) -> AINoticeText? {
        guard case .failure(let fallo) = SharedAIFailure.read(AIHTTPReply(status: estado, body: Data(cuerpo.utf8)), sent: [:]) else { return nil }
        return AINoticeText(.shared(fallo))
    }

    private func sesion(_ servicios: AppServices, alta: String) async throws -> SessionModel {
        let session = SessionModel(services: servicios, defaults: defaults, colorStore: MemoryColorPairStore())
        try await session.signUp(SignUpForm(username: alta, password: contrasena, passwordConfirmation: contrasena))
        return session
    }

    /// El servidor ya no acepta la sesión: la app lo ve al refrescar.
    private func rechaza(_ session: SessionModel) async throws {
        try await session.services.auth.signOut()
        try? await session.refresh()
        XCTAssertEqual(session.state, .signedOut)
    }

    private func fuente(_ archivo: String) throws -> String {
        try String(contentsOf: URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Sources/\(archivo)"), encoding: .utf8)
    }
}

#if os(iOS)
/// Lo que lee VoiceOver y lo que se puede tocar, leído de las pantallas de verdad. Datos inventados.
@MainActor
final class IAAccesibilidadTests: IACaso {
    private struct Elemento {
        var etiqueta: String, valor: String, rasgos: UIAccessibilityTraits
    }

    private var window: UIWindow!

    /// SwiftUI solo prepara lo que lee VoiceOver si hay quien lo lea. Es lo que activan las pruebas de interfaz.
    private static func automatizacion(_ si: Bool) throws {
        let biblioteca = try XCTUnwrap(dlopen("/usr/lib/libAccessibility.dylib", RTLD_NOW))
        let funcion = try XCTUnwrap(dlsym(biblioteca, "_AXSSetAutomationEnabled"))
        unsafeBitCast(funcion, to: (@convention(c) (Int32) -> Void).self)(si ? 1 : 0)
    }

    override func setUp() async throws {
        try await super.setUp()
        try Self.automatizacion(true)
        let escena = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        window = UIWindow(windowScene: escena)
        // Muy alta: un formulario solo crea las filas que se ven.
        window.frame = CGRect(x: 0, y: 0, width: 393, height: 3000)
    }

    override func tearDown() async throws {
        window.isHidden = true
        window = nil
        try Self.automatizacion(false)
        try await super.tearDown()
    }

    private func ensena(_ vista: some View) {
        window.rootViewController = UIHostingController(rootView: vista.environment(\.locale, AppRegion.locale))
        window.isHidden = false
    }

    private func elementos() -> [Elemento] {
        window.layoutIfNeeded()
        var todos: [Elemento] = []
        func recorre(_ objeto: NSObject) {
            if objeto.isAccessibilityElement {
                todos.append(Elemento(etiqueta: objeto.accessibilityLabel ?? "", valor: objeto.accessibilityValue ?? "", rasgos: objeto.accessibilityTraits))
                return
            }
            if let hijos = objeto.accessibilityElements, !hijos.isEmpty {
                hijos.compactMap { $0 as? NSObject }.forEach(recorre)
            } else if let vista = objeto as? UIView {
                vista.subviews.forEach(recorre)
            }
        }
        recorre(window)
        return todos
    }

    private struct NoSeLee: Error, CustomStringConvertible { var description: String }

    private func busca(_ etiqueta: String) async throws -> Elemento {
        for _ in 0..<100 {
            if let uno = elementos().first(where: { $0.etiqueta == etiqueta }) { return uno }
            try? await Task.sleep(for: .milliseconds(10))
        }
        throw NoSeLee(description: "no se lee «\(etiqueta)»; hay: \(elementos().map(\.etiqueta))")
    }

    func testVoiceOverLeeElGastoYQueClaveSeUsaComoDicenLosTextos() async throws {
        let sesion = await IAMuestras.sesion(IAMuestras.conAcceso, clave: true)
        ensena(NavigationStack { AISettingsView() }.environment(sesion))
        let compartida = try await busca("La compartida. Hasta 20 dólares al mes. No pagas nada.")
        XCTAssertEqual(compartida.valor, "Sin seleccionar, 1 de 2")
        XCTAssertEqual(compartida.rasgos.contains(.button), true)
        XCTAssertEqual(compartida.rasgos.contains(.selected), false)
        let propia = try await busca("La tuya. Termina en k7Qm. La pagas tú en Anthropic.")
        XCTAssertEqual(propia.valor, "Seleccionada, 2 de 2")
        sesion.ai.choose(.shared)
        let dia = try XCTUnwrap(IAMuestras.periodo.renewalText())
        _ = try await busca("Tu gasto en diciembre: 8,80 dólares de 20. Te quedan 11,20 dólares. Se renueva el \(dia).")
        // La barra y las cifras no se leen aparte.
        sinDolarSuelto()
    }

    func testVoiceOverLeeLasPersonasYElInterruptorComoDicenLosTextos() async throws {
        let sesion = await IAMuestras.sesion(IAMuestras.dueno, panel: IAMuestras.panel)
        ensena(NavigationStack { AIPanelView() }.environment(sesion).toggleStyle(AccentToggleStyle()))
        let ivan = try await busca("ivan. 8,80 dólares gastados, límite de 20 dólares.")
        XCTAssertEqual(ivan.rasgos.contains(.button), true)
        // Con nombre visible se lee también el usuario, que es con el que se da el acceso.
        let nora = try await busca("Nora, nora. Ha llegado a su límite de 10 dólares.")
        XCTAssertEqual(nora.rasgos.contains(.button), true)
        let interruptor = try await busca("Clave encendida, Al apagarla, nadie puede usarla. Tú tampoco.")
        XCTAssertEqual(interruptor.valor, "1", "activado")
    }

    // MARK: Los importes, con «dólares» como en Android: las mismas frases e importes que LeidoIaTest

    /// Nada de lo que lee VoiceOver en la pantalla lleva «$».
    private func sinDolarSuelto(_ linea: UInt = #line) {
        let sueltos = elementos().map { $0.etiqueta + $0.valor }.filter { $0.contains("$") }
        XCTAssertEqual(sueltos, [], line: linea)
    }

    private func panel(_ personas: [SharedAIPerson]) -> SharedAIPanel {
        SharedAIPanel(isActive: true, limitCents: 10_000, spentCents: 3140, leftCents: 6860, period: IAMuestras.periodo, people: personas)
    }

    func testVoiceOverEnLaHojaDeUnaPersonaDiceLeQuedanConDolares() async throws {
        let sesion = await IAMuestras.sesion(IAMuestras.dueno, panel: IAMuestras.panel), dia = try XCTUnwrap(IAMuestras.periodo.renewalText())
        ensena(AIPersonView(person: IAMuestras.personas[1], period: IAMuestras.periodo).environment(sesion))
        _ = try await busca("Gasto en diciembre: 8,80 dólares de 20. Le quedan 11,20 dólares. Se renueva el \(dia).")
        sinDolarSuelto()
    }

    func testVoiceOverLeeDolaresEnElPanelYEnSuFila() async throws {
        let dia = try XCTUnwrap(IAMuestras.periodo.renewalText())
        let marta = IAMuestras.personas[0], ivan = IAMuestras.personas[1]
        let nora = SharedAIPerson(username: "nora", limitCents: 1000, spentCents: 1000, isAtLimit: true)
        let lucia = SharedAIPerson(username: "lucia", limitCents: 100, spentCents: 40)
        let leidos = [marta: "marta (tú). 12,60 dólares gastados, sin límite propio.", ivan: "ivan. 8,80 dólares gastados, límite de 20 dólares.",
                      nora: "nora. Ha llegado a su límite de 10 dólares.", lucia: "lucia. 0,40 dólares gastados, límite de 1 dólar."]
        for (personas, quien, queda) in [([marta, ivan, nora], "2 personas y tú", " entre todos"), ([marta, lucia], "1 persona y tú", " entre todos"),
                                         ([marta], "Solo la usas tú", "")] {
            let sesion = await IAMuestras.sesion(IAMuestras.dueno, panel: panel(personas))
            ensena(NavigationStack { AISettingsView() }.environment(sesion))
            _ = try await busca("Quién puede usar mi clave, \(quien) · 31,40 dólares en diciembre")
            sinDolarSuelto()
            ensena(NavigationStack { AIPanelView() }.environment(sesion).toggleStyle(AccentToggleStyle()))
            _ = try await busca("Gasto en diciembre: 31,40 dólares de 100. Quedan 68,60 dólares\(queda). Se renueva el \(dia).")
            for persona in personas where personas.count > 1 { _ = try await busca(try XCTUnwrap(leidos[persona])) }
            sinDolarSuelto()
        }
    }

    /// Lo que se ve sigue con «$»; lo que se lee en el aviso y lo que se anuncia al llegar, con «dólares».
    func testVoiceOverLeeDolaresEnLosAvisosDelLimiteAlImportar() async throws {
        let dia = try XCTUnwrap(IAMuestras.periodo.renewalText())
        for (tope, queda, titulo, detalle, visto) in [
            (2000, 3, "Te quedan 0,03 dólares y esta petición puede costar más", "Se renueva el \(dia).", "0,03\u{A0}$"),
            (2000, 0, "Has llegado a tu límite de este mes", "Son 20 dólares y se renueva el \(dia). Mientras, sigue a mano.", "20\u{A0}$"),
            (100, 0, "Has llegado a tu límite de este mes", "Son 1 dólar y se renueva el \(dia). Mientras, sigue a mano.", "1\u{A0}$")
        ] {
            let datos = #","tope_centimos":\#(tope),"queda_centimos":\#(queda),"mes":"2026-12","renueva":"2027-01-01T00:00:00Z""#
            let peticion = try await abreImportacion(respuestas: [ServidorIAFalso.error("limite_persona", datos)])
            _ = try await busca("\(titulo), \(detalle)")
            sinDolarSuelto()
            guard case .failed(let problema) = peticion.phase else { XCTFail(titulo); continue }
            let aviso = AINoticeText(problema)
            XCTAssertEqual(aviso.announcement, "\(titulo). \(detalle)")
            XCTAssertTrue((aviso.title + aviso.detail).contains(visto), aviso.title + aviso.detail)
        }
        XCTAssertTrue(try String(contentsOf: URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Sources/AIImportSection.swift"), encoding: .utf8).contains(".announces(text.announcement)"))
    }

    /// Sin poder leer el estado, solo quien tenía acceso la última vez ve algo de la compartida. Se mira todo lo que lee VoiceOver.
    func testSinPoderLeerElEstadoNadaDaPistasAQuienNoTeniaAcceso() async throws {
        let pistas = ["tu gasto", "compartid", "propia clave", "servidor", "acceso", "pagarías", "límite de todos"]
        // Lo leído antes, por orden; nulo si nunca se ha podido.
        let casos: [(leido: [SharedAIStatus], tenia: Bool)] = [([], false), ([IAMuestras.conAcceso], true), ([IAMuestras.conAcceso, .unauthorized], false)]
        for conClave in [false, true] {
            for (indice, caso) in casos.enumerated() {
                let cuenta = UUID(), nombre = "clave: \(conClave), caso \(indice)"
                llaves = MemoryAIKeyStore(conClave ? IAMuestras.clave(cuenta) : nil)
                let servidor = ServidorIAFalso(), servicios = IAMuestras.servicios(servidor, anthropic, llaves: llaves)
                let antes = AIModel(services: servicios, defaults: defaults)
                for estado in caso.leido {
                    await servidor.pon(estado: estado)
                    await abre(antes, cuenta)
                    if estado.isAuthorized { antes.choose(.shared) }
                }
                await servidor.pon(estado: nil)
                let sesion = SessionModel(services: servicios, defaults: defaults, colorStore: MemoryColorPairStore())
                await abre(sesion.ai, cuenta)
                ensena(NavigationStack { AISettingsView() }.environment(sesion).toggleStyle(AccentToggleStyle()))
                _ = try await busca(caso.tenia ? "No podemos cargar tu gasto." : "No podemos cargar la IA.")
                let leido = elementos().map { $0.etiqueta + " " + $0.valor }
                if caso.tenia {
                    XCTAssertFalse(leido.contains { $0.contains("No podemos cargar la IA") }, nombre)
                } else {
                    for pista in pistas { XCTAssertFalse(leido.contains { $0.localizedCaseInsensitiveContains(pista) }, "\(nombre): \(pista) en \(leido)") }
                }
            }
        }
    }

    func testAlImportarSinAccesoElAvisoOfreceLaClaveGuardada() async throws {
        for (conClave, texto) in [(true, "Puedes usar tu clave o seguir a mano."),
                                  (false, "Para seguir usándola, pon tu propia clave. También puedes seguir a mano.")] {
            _ = try await abreImportacion(respuestas: [ServidorIAFalso.error("sin_autorizar")], conClave: conClave)
            _ = try await busca("Ya no tienes acceso a la IA, " + texto)
        }
    }

    // MARK: «Importar» nunca se bloquea

    func testImportarSigueDisponibleConCadaAviso() async throws {
        let limite = #","tope_centimos":2000,"queda_centimos":0,"mes":"2026-12","renueva":"2027-01-01T00:00:00Z""#
        let poco = limite.replacingOccurrences(of: #""queda_centimos":0"#, with: #""queda_centimos":3"#)
        let casos: [(String, SharedAIFailure?)] = [
            (ServidorIAFalso.error("sin_sesion"), .noSession), (ServidorIAFalso.error("sin_autorizar"), .notAuthorized),
            (ServidorIAFalso.error("ia_desactivada"), .turnedOff), (ServidorIAFalso.error("limite_persona", limite), nil),
            (ServidorIAFalso.error("limite_persona", poco), nil), (ServidorIAFalso.error("limite_total", limite), nil),
            (ServidorIAFalso.error("demasiado_grande"), .tooBig), (ServidorIAFalso.error("peticion_no_valida"), .invalidRequest),
            (ServidorIAFalso.error("ia_no_disponible"), .unavailable), (ServidorIAFalso.error("ia_rechaza"), .refused),
            (ServidorIAFalso.error("respuesta_ilegible"), .unreadable), (ServidorIAFalso.error("uno_nuevo"), .unknown)
        ]
        for (respuesta, esperado) in casos {
            let peticion = try await abreImportacion(respuestas: Array(repeating: respuesta, count: 8))
            guard case .failed(let problema) = peticion.phase else { XCTFail(respuesta); continue }
            if let esperado { XCTAssertEqual(problema, .shared(esperado)) }
            _ = try await busca("\(AINoticeText(problema).spokenTitle), \(AINoticeText(problema).spokenDetail)")
            let importar = try await busca("Importar 2 movimientos")
            XCTAssertEqual(importar.rasgos.contains(.notEnabled), false, respuesta)
        }
    }

    func testImportarSigueDisponibleMientrasLaIAPiensa() async throws {
        let peticion = try await abreImportacion(respuestas: [], retenida: true)
        XCTAssertTrue(peticion.isThinking)
        let importar = try await busca("Importar 2 movimientos")
        XCTAssertEqual(importar.rasgos.contains(.notEnabled), false)
        peticion.stop()
    }

    /// La pantalla de verdad con un archivo ya leído, y la IA que contesta `respuestas`.
    private func abreImportacion(respuestas: [String], retenida: Bool = false, conClave: Bool = false) async throws -> AIRequestModel {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: respuestas)
        let session = SessionModel(services: IAMuestras.servicios(servidor, anthropic, llaves: llaves), defaults: defaults, colorStore: MemoryColorPairStore())
        let clave = "contrasena-de-prueba"
        try await session.signUp(SignUpForm(username: "ana", password: clave, passwordConfirmation: clave))
        try await session.createHousehold(name: "Casa")
        if conClave {
            let cuenta = try XCTUnwrap(session.ai.account)
            _ = llaves.save(IAMuestras.clave(cuenta))
            session.ai.sessionEnded()
            session.ai.open(cuenta)
        }
        await session.ai.lee()
        session.ai.setPermission(true, for: .shared)
        await servidor.retiene(retenida)
        let modelos = try XCTUnwrap(session.models)
        _ = await modelos.finance.createAccount(AccountDraft(name: "Corriente"))
        let texto = "Fecha;Concepto;Importe\n05/10/2026;Musica inventada;-9,99\n05/11/2026;Musica inventada;-9,99", tabla = CSVTable.parse(texto)
        let archivo = CSVLoadedFile(fileName: "inventado.csv", text: texto, table: tabla, mapping: CSVMapping.detect(in: tabla),
                                    usedSavedFormat: false, savedAccount: modelos.finance.activeAccounts.first?.id)
        let peticion = AIRequestModel()
        ensena(NavigationStack { CSVImportView(opening: archivo, request: peticion) }
            .environment(session).environment(UndoCenter()).environment(modelos.finance).environment(modelos.planning))
        _ = try await busca("Importar 2 movimientos")
        pide(peticion, session.ai)
        if !retenida { await espera { !peticion.isThinking } }
        return peticion
    }
}
#endif
