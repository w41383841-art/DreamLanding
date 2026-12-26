import ActivityKit
import Foundation

struct DreamAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        var pose: String
        var companionNote: String
        var pendingCount: Int
        var pickupCode: String?
        var stationName: String?
        var summaryText: String
    }

    var title: String
}
