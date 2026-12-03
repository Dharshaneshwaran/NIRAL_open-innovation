import Foundation

struct Team: Decodable, Identifiable, Hashable {
    let id: String
    let name: String
    let role: String
}

struct MeResponse: Decodable {
    let userId: String
    let displayName: String
    let teams: [Team]
}

struct SavedBy: Decodable {
    let userId: String
    let displayName: String
}

struct ClusterReference: Decodable {
    let id: String
    let label: String
}

struct Item: Decodable, Identifiable {
    let id: String
    let type: String
    let status: String
    let extractionStatus: String?
    let title: String?
    let sourceDomain: String?
    let url: String?
    let thumbnailUrl: String?
    let summary: String?
    let tags: [String]
    let savedBy: SavedBy
    let createdAt: String
    let cluster: ClusterReference?
}

struct Chunk: Decodable, Identifiable {
    let id: Int
    let kind: String
    let heading: String?
    let content: String
    let startMs: Int?
    let endMs: Int?
}

struct ItemImage: Decodable, Identifiable {
    let id: String
    let role: String
    let url: String
    let frameMs: Int?
    let ocrText: String?
    let description: String?
}

struct ItemDetail: Decodable, Identifiable {
    let id: String
    let type: String
    let status: String
    let extractionStatus: String?
    let title: String?
    let sourceDomain: String?
    let url: String?
    let thumbnailUrl: String?
    let summary: String?
    let tags: [String]
    let savedBy: SavedBy
    let createdAt: String
    let cluster: ClusterReference?
    let note: String?
    let sharedText: String?
    let author: String?
    let publishedAt: String?
    let durationMs: Int?
    let error: String?
    let chunks: [Chunk]?
    let images: [ItemImage]?
    let collections: [Collection]?
}

struct Collection: Decodable, Identifiable, Hashable {
    let id: String
    let name: String
}

struct ItemsEnvelope: Decodable {
    let items: [Item]
    let nextCursor: String?
}

struct ItemEnvelope: Decodable {
    let item: Item
}

struct ItemDetailEnvelope: Decodable {
    let item: ItemDetail
}

struct SearchMatch: Decodable {
    let kind: String
    let snippet: String
    let startMs: Int?
}

struct SearchResult: Decodable, Identifiable {
    let item: Item
    let score: Double
    let match: SearchMatch
    var id: String { item.id }
}

struct SearchEnvelope: Decodable {
    let results: [SearchResult]
}

struct CollectionsEnvelope: Decodable {
    let collections: [Collection]
}

struct MapPoint: Decodable, Identifiable {
    let id: String
    let x: Double
    let y: Double
    let clusterId: String?
    let type: String
    let title: String?
    let thumbnailUrl: String?
    let savedBy: String
}

struct MapCluster: Decodable, Identifiable {
    let id: String
    let label: String
    let keywords: [String]
    let size: Int
    let center: [Double]
}

struct MapEnvelope: Decodable {
    let clusters: [MapCluster]
    let points: [MapPoint]
    let pendingCount: Int
}

struct InviteEnvelope: Decodable {
    let code: String
    let expiresAt: String
}

struct TeamEnvelope: Decodable {
    let team: Team
}

struct UploadEnvelope: Decodable {
    let uploadId: String
    let uploadUrl: URL
    let headers: [String: String]
}

struct PendingShare: Codable {
    let url: String?
    let text: String?
    let note: String
    let tags: [String]
    let typeHint: String?
    let filename: String?
    let contentType: String?
    let attachmentData: Data?
}

struct APIErrorEnvelope: Decodable {
    struct Detail: Decodable {
        let message: String
    }
    let error: Detail
}

struct CreateItemBody: Encodable {
    let url: String?
    let uploadId: String?
    let text: String?
    let sharedText: String?
    let note: String?
    let tags: [String]
    let typeHint: String?
    let collectionId: String?
}

struct NoteTagsBody: Encodable {
    let note: String
    let tags: [String]
}

struct TeamCreateBody: Encodable {
    let name: String
    let displayName: String
}

struct InviteAcceptBody: Encodable {
    let displayName: String
}

struct CollectionCreateBody: Encodable {
    let name: String
}

struct CollectionItemBody: Encodable {
    let itemId: String
}

struct UploadCreateBody: Encodable {
    let filename: String
    let contentType: String
    let sizeBytes: Int
}
