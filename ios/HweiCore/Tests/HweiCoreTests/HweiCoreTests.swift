import Foundation
import XCTest
@testable import HweiCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

final class HweiDateTests: XCTestCase {

    func testLitLesDatesALaMicrosecondeDuBackend() throws {
        let date = try XCTUnwrap(HweiDate.parse("2026-10-18T21:31:24.160301Z"))
        let expected = try XCTUnwrap(HweiDate.parse("2026-10-18T21:31:24.160Z"))
        XCTAssertEqual(date, expected)
    }

    func testLitLesDatesSansFractionEtAvecDecalage() throws {
        let utc = try XCTUnwrap(HweiDate.parse("2026-10-21T16:00:00Z"))
        let paris = try XCTUnwrap(HweiDate.parse("2026-10-21T18:00:00+02:00"))
        XCTAssertEqual(utc, paris)
        XCTAssertNotNil(HweiDate.parse("2026-10-21T16:00:00.5Z"))
        XCTAssertNil(HweiDate.parse("demain"))
    }

    func testAllerRetourJSON() throws {
        let draft = TaskDraft(title: "Réviser", dueAt: HweiDate.parse("2026-10-21T16:00:00Z"))
        let data = try HweiDate.encoder.encode(draft)
        let decoded = try HweiDate.decoder.decode(TaskDraft.self, from: data)
        XCTAssertEqual(decoded, draft)
        XCTAssertFalse(String(decoding: data, as: UTF8.self).contains("remindAt"), "les champs vides sont omis")
    }
}

final class SSEParserTests: XCTestCase {

    private func parse(_ lines: [String]) -> [SSEMessage] {
        var parser = SSEParser()
        var messages = lines.compactMap { parser.feed(line: $0) }
        if let last = parser.finish() {
            messages.append(last)
        }
        return messages
    }

    func testLitDesEvenementsNommes() {
        XCTAssertEqual(parse(["event: progress", "data: {\"a\":1}", "", "event:done", "data:{}", ""]), [
            SSEMessage(event: "progress", data: "{\"a\":1}"),
            SSEMessage(event: "done", data: "{}"),
        ])
    }

    func testIgnoreLesCommentairesEtGereLesCR() {
        XCTAssertEqual(parse([": ping", "", "data: ok\r", "\r"]), [SSEMessage(event: "message", data: "ok")])
    }

    func testJoindLesLignesDataEtEmetLeDernierEvenement() {
        XCTAssertEqual(parse(["data: a", "data: b"]), [SSEMessage(event: "message", data: "a\nb")])
    }
}

final class ModelsTests: XCTestCase {

    func testDecodeLesEvenementsDuChat() throws {
        let conversation = try ChatEvent.decode(event: "conversation", data: """
            {"id":"6f1c2a8e-0000-4000-8000-000000000001","title":"Salut","createdAt":"2026-10-18T21:31:24.160301Z","updatedAt":"2026-10-18T21:31:24.160301Z"}
            """)
        guard case .conversation(let c) = conversation else { return XCTFail("\(conversation)") }
        XCTAssertEqual(c.title, "Salut")

        XCTAssertEqual(try ChatEvent.decode(event: "progress", data: #"{"agent":"Agenda","detail":"lecture"}"#),
                       .progress(agent: "Agenda", detail: "lecture"))
        XCTAssertEqual(try ChatEvent.decode(event: "error", data: #"{"message":"Budget atteint"}"#), .error("Budget atteint"))
        XCTAssertEqual(try ChatEvent.decode(event: "done", data: "{}"), .done)
        XCTAssertEqual(try ChatEvent.decode(event: "nouveau", data: "{}"), .unknown("nouveau"))
    }

    func testDecodeUneActionAvecUnContenuLibre() throws {
        let event = try ChatEvent.decode(event: "action", data: """
            {"id":"6f1c2a8e-0000-4000-8000-000000000002","conversationId":null,"kind":"mail.send","executor":"SERVER",
             "summary":"Envoyer « Re: Planning »","payload":{"to":["tuteur@entreprise.fr"],"subject":"Re: Planning","threadId":null},
             "status":"PENDING","result":null,"createdAt":"2026-10-18T21:31:24Z","decidedAt":null}
            """)
        guard case .action(let action) = event else { return XCTFail("\(event)") }
        XCTAssertEqual(action.status, .pending)
        XCTAssertEqual(action.payload["to"]?.text, "tuteur@entreprise.fr")
        XCTAssertEqual(action.payload["threadId"], .null)
        XCTAssertFalse(action.runsOnDesktop)
    }
}

final class ErrorAndEndpointTests: XCTestCase {

    func testRemonteLeMessageDuProblemDetail() {
        let body = Data(#"{"title":"Opération impossible","detail":"L'action est déjà dans l'état EXECUTED"}"#.utf8)
        XCTAssertEqual(HweiError.from(status: 409, body: body).message, "L'action est déjà dans l'état EXECUTED")
        XCTAssertEqual(HweiError.from(status: 401, body: Data()).status, 401)
        XCTAssertEqual(HweiError.from(status: 500, body: Data("oups".utf8)).message, "Le serveur Hwei a répondu 500")
    }

    func testConstruitLesRequetesAvecLeJeton() throws {
        let base = try XCTUnwrap(URL(string: "https://pc.tailnet.ts.net/"))
        let request = try XCTUnwrap(Endpoint.tasks(done: true).request(baseURL: base, token: "secret"))
        XCTAssertEqual(request.url?.absoluteString, "https://pc.tailnet.ts.net/api/v1/tasks?filter=DONE")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer secret")
        XCTAssertEqual(request.httpMethod, "GET")
    }

    func testLeChatEstUneRequeteEnFluxAvecSonCorpsJSON() throws {
        let base = try XCTUnwrap(URL(string: "https://pc.tailnet.ts.net"))
        let request = try XCTUnwrap(Endpoint.chat(conversationId: nil, message: "Salut").request(baseURL: base, token: "t"))
        XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "text/event-stream")
        let body = try XCTUnwrap(request.httpBody)
        XCTAssertEqual(try JSONSerialization.jsonObject(with: body) as? [String: String], ["message": "Salut"])
    }
}

final class ActionDetailsTests: XCTestCase {

    private func action(kind: String, payload: String) throws -> PendingAction {
        let json = """
            {"id":"6f1c2a8e-0000-4000-8000-000000000003","conversationId":null,"kind":"\(kind)","executor":"SERVER",
             "summary":"Résumé court","payload":\(payload),"status":"PENDING","result":null,
             "createdAt":"2026-10-18T21:31:24Z","decidedAt":null}
            """
        return try HweiDate.decoder.decode(PendingAction.self, from: Data(json.utf8))
    }

    func testMontreLesNotesDuneTacheAbsentesDuResume() throws {
        let task = try action(kind: "task.create", payload: """
            {"title":"Payer la facture","notes":"Virement vers le compte indiqué dans le mail","dueAt":"2026-10-21T16:00:00Z","remindAt":null}
            """)
        let details = task.details
        XCTAssertEqual(details.map(\.label), ["Titre", "Échéance", "Notes"], "un rappel vide n'est pas affiché")
        XCTAssertEqual(details.last, ActionDetail(label: "Notes", value: "Virement vers le compte indiqué dans le mail", long: true))
        XCTAssertNotEqual(details[1].value, "2026-10-21T16:00:00Z", "la date est affichée en clair")
    }

    func testMontreLeLieuEtLaDescriptionDunEvenement() throws {
        let event = try action(kind: "calendar.create_event", payload: """
            {"title":"Réunion","start":"2026-10-21T16:00:00Z","end":"2026-10-21T17:00:00Z","allDay":false,
             "location":"Salle B","description":"Ordre du jour"}
            """)
        XCTAssertEqual(event.details, [
            ActionDetail(label: "Lieu", value: "Salle B"),
            ActionDetail(label: "Description", value: "Ordre du jour", long: true),
        ])
    }

    func testMontreLeSouvenirEtLAdresseExacte() throws {
        let memory = try action(kind: "memory.remember", payload: #"{"fact":"Mon tuteur s'appelle Paul","category":"PERSONNE"}"#)
        XCTAssertEqual(memory.details.map(\.value), ["Mon tuteur s'appelle Paul", "Personne"])
        let url = try action(kind: "pc.open_url", payload: #"{"url":"https://exemple.test/page?x=1"}"#)
        XCTAssertEqual(url.details, [
            ActionDetail(label: "Site", value: "exemple.test"),
            ActionDetail(label: "Adresse", value: "https://exemple.test/page?x=1", long: true),
        ])
        let mail = try action(kind: "mail.send", payload: #"{"to":["a@exemple.test","b@exemple.test"],"subject":"Objet","body":"Texte"}"#)
        XCTAssertEqual(mail.details.map(\.value), ["a@exemple.test, b@exemple.test", "Objet", "Texte"])
        XCTAssertEqual(try action(kind: "task.complete", payload: #"{"taskId":"x"}"#).details, [])
    }
}

final class ActionListTests: XCTestCase {

    private let revisions = UUID()
    private let stage = UUID()

    private func action(_ id: String, conversation: UUID?, status: String) throws -> PendingAction {
        let conversationJSON = conversation.map { "\"\($0.uuidString)\"" } ?? "null"
        let json = """
            {"id":"\(id)","conversationId":\(conversationJSON),"kind":"task.create","executor":"SERVER",
             "summary":"Ajouter une tâche","payload":{},"status":"\(status)","result":null,
             "createdAt":"2026-10-18T21:31:24Z","decidedAt":null}
            """
        return try HweiDate.decoder.decode(PendingAction.self, from: Data(json.utf8))
    }

    func testUneDecisionMetAJourLaCarteDejaAffichee() throws {
        let pending = try action("6f1c2a8e-0000-4000-8000-000000000010", conversation: revisions, status: "PENDING")
        let executed = try action("6f1c2a8e-0000-4000-8000-000000000010", conversation: revisions, status: "EXECUTED")

        let list = ActionList.upsert(executed, into: [pending], current: revisions)

        XCTAssertEqual(list.map(\.status), [.executed])
    }

    func testUneDecisionRevenueApresUnChangementDeConversationNyApparaitPas() throws {
        let decided = try action("6f1c2a8e-0000-4000-8000-000000000011", conversation: revisions, status: "EXECUTED")

        XCTAssertTrue(ActionList.upsert(decided, into: [], current: stage).isEmpty)
        XCTAssertTrue(ActionList.upsert(decided, into: [], current: nil).isEmpty, "nouvelle discussion ouverte")
        XCTAssertEqual(ActionList.upsert(decided, into: [], current: revisions).count, 1)
    }
}

final class StreamTargetTests: XCTestCase {

    private let revisions = UUID()
    private let stage = UUID()

    func testLaReponseSAfficheDansLaConversationDeLEnvoi() {
        let target = StreamTarget(conversation: revisions)
        XCTAssertTrue(target.isVisible(current: revisions))
        XCTAssertFalse(target.isVisible(current: stage), "l'utilisateur a ouvert une autre conversation")
        XCTAssertFalse(target.isVisible(current: nil), "l'utilisateur a commencé une nouvelle discussion")
    }

    func testUneNouvelleDiscussionPrendLIdentifiantDuServeur() {
        var target = StreamTarget(conversation: nil)
        XCTAssertEqual(target.adopt(revisions, current: nil), revisions)
        XCTAssertEqual(target.conversation, revisions)
        XCTAssertTrue(target.isVisible(current: revisions))
    }

    func testUneNouvelleDiscussionNeRamenePasLUtilisateurQuiEstPasseAilleurs() {
        var target = StreamTarget(conversation: nil)
        XCTAssertNil(target.adopt(revisions, current: stage))
        XCTAssertEqual(target.conversation, revisions)
        XCTAssertFalse(target.isVisible(current: stage))
    }
}

final class ServerAddressTests: XCTestCase {

    func testAccepteHttpsEtHttpAvecUnHote() {
        XCTAssertEqual(ServerAddress.parse("  https://mon-pc.tailnet.ts.net \n")?.absoluteString, "https://mon-pc.tailnet.ts.net")
        XCTAssertNotNil(ServerAddress.parse("http://192.168.1.20:8080"), "http est accepté sur le réseau local (H19)")
    }

    func testRefuseLesAutresSchemasEtLesIdentifiants() {
        XCTAssertNil(ServerAddress.parse("ftp://mon-pc"))
        XCTAssertNil(ServerAddress.parse("mon-pc.tailnet.ts.net"))
        XCTAssertNil(ServerAddress.parse("https://ali:secret@mon-pc.tailnet.ts.net"))
    }

    func testLeMessageDErreurCiteLesDeuxSchemasAcceptes() {
        XCTAssertTrue(ServerAddress.invalidMessage.contains("https://"))
        XCTAssertTrue(ServerAddress.invalidMessage.contains("http://"), "http est accepté : le message doit le dire")
    }
}

final class JSONValueTextTests: XCTestCase {

    func testLesNombresSontLisiblesSansArreterLAppli() {
        XCTAssertEqual(JSONValue.number(42).text, "42")
        XCTAssertEqual(JSONValue.number(2.5).text, "2.5")
        XCTAssertNotNil(JSONValue.number(1e20).text, "un très grand nombre ne doit plus faire planter Int(_:)")
    }
}
