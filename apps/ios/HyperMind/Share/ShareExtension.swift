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

    private func loadInput() {
        let items = context?.inputItems as? [NSExtensionItem] ?? []
        guard let provider = items.compactMap(\.attachments).flatMap({ $0 }).first else { return }
        if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
            provider.loadItem(forTypeIdentifier: UTType.url.identifier, options: nil) { [weak self] item, _ in
                Task { @MainActor in
                    if let url = item as? URL { self?.content = url.absoluteString }
                    else if let value = item as? String { self?.content = value }
                }
            }
        } else if provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
            provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) { [weak self] item, _ in
                Task { @MainActor in self?.content = item as? String ?? "" }
            }
        } else if let identifier = provider.registeredTypeIdentifiers.first(where: {
            guard let type = UTType($0) else { return false }
            return type.conforms(to: .image) || type == .pdf || type.conforms(to: .plainText)
        }) {
            provider.loadItem(forTypeIdentifier: identifier, options: nil) { [weak self] item, _ in
                Task { @MainActor in self?.readAttachment(item, identifier: identifier) }
            }
        }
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
                tags: tags.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) },
                typeHint: typeHint == "unknown" ? nil : typeHint,
                filename: filename,
                contentType: contentType,
                attachmentData: attachmentData
            )

            do {
                guard let apiURL = UserDefaults(suiteName: SharedConfiguration.appGroup)?.string(forKey: "apiBaseURL"),
                      let baseURL = URL(string: apiURL),
                      let token = TokenStore.read(),
                      let teamID = UserDefaults(suiteName: SharedConfiguration.appGroup)?.string(forKey: "teamID") else {
                    try PendingShareQueue.enqueue(pending)
                    status = "Will be saved when you open HyperMind."
                    finishAfterDelay()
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
                        sharedText: nil, note: pending.note.isEmpty ? nil : pending.note,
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
                do {
                    try PendingShareQueue.enqueue(pending)
                    status = "Will be saved when you open HyperMind. \(error.localizedDescription)"
                    finishAfterDelay()
                } catch {
                    status = error.localizedDescription
                }
            } catch {
                do {
                    try PendingShareQueue.enqueue(pending)
                    status = "Will be saved when you open HyperMind."
                    finishAfterDelay()
                } catch {
                    status = error.localizedDescription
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
