import SwiftUI
import UniformTypeIdentifiers
import UIKit

final class ShareViewController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        let model = ShareComposerModel(context: extensionContext)
        let host = UIHostingController(rootView: ShareComposeView(model: model))
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
    }
}

@MainActor
final class ShareComposerModel: ObservableObject {
    @Published var content = ""
    @Published var note = ""
    @Published var tags = ""
    @Published var typeHint = "unknown"
    @Published var status: String?
    @Published var saving = false

    private let context: NSExtensionContext?
    private var filename: String?
    private var contentType: String?
    private var attachmentData: Data?
    private var didComplete = false

    init(context: NSExtensionContext?) {
        self.context = context
        loadInput()
    }

    /// Text the host app sent with the share (e.g. "Check this out <link>"), sent as `shared_text`
    /// (docs/07-ios-app.md section 4).
    private var sharedText: String?

    /// Reads the shared input. Social apps (Instagram, X, Threads) often send several attachments,
    /// for example a preview image and the link, so every attachment is checked, not only the first.
    /// Order: web link, then text, then a file or image.
    private func loadInput() {
        let items = context?.inputItems as? [NSExtensionItem] ?? []
        let providers = items.flatMap { $0.attachments ?? [] }
        // Some apps put the text (with the link) on the item itself instead of an attachment.
        let itemText = items
            .compactMap { $0.attributedContentText?.string }
            .first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

        if let provider = providers.first(where: {
            $0.hasItemConformingToTypeIdentifier(UTType.url.identifier)
                && !$0.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier)
        }) {
            loadText(from: provider, identifier: UTType.url.identifier, fallback: itemText)
        } else if let provider = providers.first(where: {
            $0.hasItemConformingToTypeIdentifier(UTType.plainText.identifier)
        }) {
            loadText(from: provider, identifier: UTType.plainText.identifier, fallback: itemText)
        } else if let match = firstFile(in: providers) {
            let (provider, identifier) = match
            provider.loadItem(forTypeIdentifier: identifier, options: nil) { [weak self] item, error in
                let message = error?.localizedDescription
                Task { @MainActor in
                    if let message, item == nil {
                        self?.status = "Could not read the shared file: \(message)"
                    } else {
                        self?.readAttachment(item, identifier: identifier)
                    }
                }
            }
        } else if let itemText {
            applyShared(itemText)
        } else {
            status = "HyperMind could not read what was shared. Copy the link and paste it above."
        }
    }

    private func firstFile(in providers: [NSItemProvider]) -> (NSItemProvider, String)? {
        for provider in providers {
            if let identifier = provider.registeredTypeIdentifiers.first(where: {
                guard let type = UTType($0) else { return false }
                return type.conforms(to: .image) || type == .pdf || type.conforms(to: .plainText)
            }) {
                return (provider, identifier)
            }
        }
        return nil
    }

    /// Loads a link or text. Converts the result to a String inside the callback, so only a
    /// String crosses to the main actor.
    private func loadText(from provider: NSItemProvider, identifier: String, fallback: String?) {
        provider.loadItem(forTypeIdentifier: identifier, options: nil) { [weak self] item, error in
            let text: String?
            if let url = item as? URL {
                text = url.absoluteString
            } else if let value = item as? String {
                text = value
            } else if let data = item as? Data {
                text = String(data: data, encoding: .utf8)
            } else {
                text = nil
            }
            let message = error?.localizedDescription
            Task { @MainActor in
                guard let self else { return }
                if let text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    self.applyShared(text)
                } else if let fallback {
                    self.applyShared(fallback)
                } else {
                    self.status = "Could not read the shared link\(message.map { ": \($0)" } ?? ""). Copy the link and paste it above."
                }
            }
        }
    }

    /// If the shared text is or contains a web link, the link is saved as `url` and the full text
    /// as `shared_text`; otherwise the text is saved as a text note.
    private func applyShared(_ raw: String) {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let link = Self.firstWebLink(in: text) {
            content = link
            sharedText = (text == link) ? nil : String(text.prefix(20_000))   // API limit (items.rs MAX_TEXT)
        } else {
            content = text
            sharedText = nil
        }
    }

    private static func firstWebLink(in text: String) -> String? {
        if let url = URL(string: text), ["http", "https"].contains(url.scheme?.lowercased() ?? "") {
            return text
        }
        guard let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) else {
            return nil
        }
        let range = NSRange(text.startIndex..., in: text)
        for match in detector.matches(in: text, options: [], range: range) {
            if let url = match.url, ["http", "https"].contains(url.scheme?.lowercased() ?? "") {
                return url.absoluteString
            }
        }
        return nil
    }

    private func readAttachment(_ item: NSSecureCoding?, identifier: String) {
        guard let type = UTType(identifier) else { return }
        do {
            if let url = item as? URL {
                let access = url.startAccessingSecurityScopedResource()
                defer { if access { url.stopAccessingSecurityScopedResource() } }
                attachmentData = try Data(contentsOf: url)
                filename = url.lastPathComponent
            } else if let data = item as? Data {
                attachmentData = data
                filename = "shared-file.\(type.preferredFilenameExtension ?? "dat")"
            } else if let image = item as? UIImage {
                attachmentData = image.jpegData(compressionQuality: 0.82)
                filename = "shared-image.jpg"
            }
            if type.conforms(to: .image), let data = attachmentData {
                attachmentData = try ImageProcessing.optimizedJPEG(data)
                filename = "shared-image.jpg"
                contentType = "image/jpeg"
            } else {
                contentType = type == .pdf ? "application/pdf" : (type.preferredMIMEType ?? "text/plain")
            }
            content = filename ?? "Shared file"
        } catch {
            status = error.localizedDescription
        }
    }

    func save() {
        guard !saving else { return }
        Task {
            saving = true
            defer { saving = false }
            let trimmed = content.trimmingCharacters(in: .whitespacesAndNewlines)
            let sharedURL = URL(string: trimmed).flatMap { ["http", "https"].contains($0.scheme?.lowercased() ?? "") ? trimmed : nil }
            let pending = PendingShare(
                url: attachmentData == nil ? sharedURL : nil,
                text: attachmentData == nil && sharedURL == nil ? trimmed : nil,
                note: note,
                tags: tags.split(separator: ",")
                    .map { $0.trimmingCharacters(in: .whitespaces) }
                    .filter { !$0.isEmpty },
                typeHint: typeHint == "unknown" ? nil : typeHint,
                filename: filename,
                contentType: contentType,
                attachmentData: attachmentData
            )

            do {
                // Settings come from the App Group, or from the shared Keychain copy when the
                // App Group is not available to the extension (SharedSettings in TokenStore.swift).
                let apiURL = SharedSettings.apiBaseURL()
                let token = TokenStore.read()
                let teamID = SharedSettings.teamID()
                guard let apiURL, let baseURL = URL(string: apiURL), let token, let teamID else {
                    var missing: [String] = []
                    if apiURL == nil { missing.append("API address") }
                    if token == nil { missing.append("sign-in token") }
                    if teamID == nil { missing.append("team") }
                    if (try? PendingShareQueue.enqueue(pending)) != nil {
                        status = "Will be saved when you open HyperMind."
                        finishAfterDelay()
                    } else {
                        status = "Open the HyperMind app, connect and pick a team, then share again. Missing: \(missing.joined(separator: ", "))."
                    }
                    return
                }
                let client = APIClient(baseURL: baseURL, token: token, teamID: teamID)
                if let data = pending.attachmentData {
                    _ = try await client.upload(
                        data: data,
                        filename: pending.filename ?? "shared-file",
                        contentType: pending.contentType ?? "application/octet-stream",
                        note: pending.note,
                        tags: pending.tags,
                        typeHint: pending.typeHint
                    )
                } else {
                    _ = try await client.createItem(CreateItemBody(
                        url: pending.url, uploadId: nil, text: pending.text,
                        sharedText: pending.url == nil ? nil : sharedText,
                        note: pending.note.isEmpty ? nil : pending.note,
                        tags: pending.tags, typeHint: pending.typeHint, collectionId: nil
                    ))
                }
                status = "Saved."
                finishAfterDelay()
            } catch let error as APIError {
                if error.statusCode == 409 {
                    status = "Already saved in this team."
                    finishAfterDelay()
                    return
                }
                if (try? PendingShareQueue.enqueue(pending)) != nil {
                    status = "Will be saved when you open HyperMind. \(error.localizedDescription)"
                    finishAfterDelay()
                } else {
                    status = "Could not save: \(error.localizedDescription)"
                }
            } catch {
                if (try? PendingShareQueue.enqueue(pending)) != nil {
                    status = "Will be saved when you open HyperMind."
                    finishAfterDelay()
                } else {
                    status = "Could not reach the HyperMind server: \(error.localizedDescription)"
                }
            }
        }
    }

    private func finishAfterDelay() {
        guard !didComplete else { return }
        didComplete = true
        Task {
            try? await Task.sleep(for: .seconds(1))
            context?.completeRequest(returningItems: nil)
        }
    }
}

private struct ShareComposeView: View {
    @ObservedObject var model: ShareComposerModel

    var body: some View {
        NavigationStack {
            Form {
                Section("Shared content") {
                    TextField("URL or text", text: $model.content, axis: .vertical)
                        .lineLimit(2...5)
                }
                Section("Details") {
                    TextField("Note", text: $model.note, axis: .vertical)
                    TextField("Tags, separated by commas", text: $model.tags)
                    Picker("Type hint", selection: $model.typeHint) {
                        ForEach(["unknown", "article", "skill", "ui_reference", "document"], id: \.self) {
                            Text($0.replacingOccurrences(of: "_", with: " ").capitalized).tag($0)
                        }
                    }
                }
                if let status = model.status { Text(status).foregroundStyle(.secondary) }
                Button {
                    model.save()
                } label: {
                    HStack {
                        Spacer()
                        if model.saving { ProgressView() } else { Text("Save to HyperMind") }
                        Spacer()
                    }
                }
                .disabled(model.saving || model.content.isEmpty)
            }
            .navigationTitle("Save to HyperMind")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { model.cancel() }
                }
            }
        }
    }
}

private extension ShareComposerModel {
    func cancel() {
        context?.cancelRequest(withError: NSError(domain: "HyperMindShare", code: 1))
    }
}
