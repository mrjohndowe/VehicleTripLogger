import CryptoKit
import Foundation
import Security

struct Vehicle: Codable, Identifiable {
    let id: Int
    let name: String
    let currentOdometer: Double
}

struct Driver: Codable, Identifiable {
    let id: Int
    let name: String
    let active: Int
}

struct MotorlogTrip: Codable, Identifiable {
    let id: Int
    let purpose: String
    let tripDate: String
    let distance: Double
}

struct Workspace: Decodable {
    struct Settings: Decodable { let unit: String }
    struct Actor: Decodable {
        let displayName: String
        let role: String
        let mobileSession: Bool?
    }
    struct MobileAssignment: Decodable {
        let vehicleId: Int
        let driverId: Int
        let driverName: String
    }
    let mobileAssignment: MobileAssignment?
    let actor: Actor
    let settings: Settings
    let today: String
    let vehicles: [Vehicle]
    let drivers: [Driver]
    let trips: [MotorlogTrip]
    let tripMetrics: Bool?
    let liveTracking: Bool?
}

struct GPSPoint: Codable {
    let lat: Double
    let lon: Double
    let time: Int64
    var stop: Bool? = nil
}

struct VehicleLocation: Decodable, Identifiable {
    let vehicleId: Int
    let latitude: Double
    let longitude: Double
    let speed: Double?
    let travelMode: String?
    let sampledMs: Int64?
    var id: Int { vehicleId }

    var mapURL: URL? {
        URL(string: "https://maps.apple.com/?ll=\(latitude),\(longitude)&q=Vehicle")
    }
}

struct TripDraft: Codable {
    var id = UUID()
    var date = ""
    var driverId: Int?
    var vehicleId: Int?
    var purpose = ""
    var start = ""
    var end = ""
    var notes = ""
    var points: [GPSPoint] = []
    var maxSpeed: Double?
}

struct LiveZoneState: Decodable {
    struct Zone: Decodable, Identifiable {
        let id: Int
        let name: String
        let radiusM: Int
    }

    struct Entry: Decodable, Identifiable {
        let id: Int
        let zoneName: String
        let driverName: String
        let vehicleName: String

        var message: String { "\(driverName) entered \(zoneName) (\(vehicleName))." }
    }

    let canCreate: Bool
    let zones: [Zone]
    let entries: [Entry]
}

struct MotorlogError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

struct MobileUpdate: Decodable {
    let available: Bool
    let url: URL?
    let message: String
}

struct MotorlogAPI {
    let site: URL
    private let token: String?

    init(address: String, token: String? = nil) throws {
        guard var components = URLComponents(string: address.trimmingCharacters(in: .whitespacesAndNewlines)),
              components.scheme?.lowercased() == "https", components.host?.isEmpty == false,
              components.user == nil, components.password == nil, components.query == nil,
              components.fragment == nil,
              token == nil || token?.range(of: #"^ml_[0-9a-fA-F]{64}$"#, options: .regularExpression) != nil
        else { throw MotorlogError("Enter your HTTPS Motorlog address and personal API token.") }
        if components.path.hasSuffix("/index.php") { components.path.removeLast("index.php".count) }
        if !components.path.hasSuffix("/") { components.path += "/" }
        guard let url = components.url else { throw MotorlogError("Invalid Motorlog address.") }
        site = url
        self.token = token
    }

    func signIn(username: String, password: String) async throws -> String {
        struct Session: Decodable { let token: String }
        let body = try JSONSerialization.data(withJSONObject: ["username": username, "password": password])
        let session: Session = try await request("mobile-login", body: body)
        return session.token
    }

    func workspace() async throws -> Workspace { try await request("state") }

    func mobileUpdate() async throws -> MobileUpdate {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.1.0"
        return try await request("mobile-update", query: [
            URLQueryItem(name: "platform", value: "ios"), URLQueryItem(name: "installed", value: version)
        ])
    }

    func locations() async throws -> [VehicleLocation] {
        struct Response: Decodable { let locations: [VehicleLocation] }
        let response: Response = try await request("live")
        return response.locations
    }

    func share(vehicleId: Int, point: GPSPoint, speed: Double?, bearing: Double?, travelMode: String?) async throws -> Bool {
        var data: [String: Any] = [
            "vehicle_id": vehicleId, "latitude": point.lat, "longitude": point.lon, "sampled_ms": point.time
        ]
        if let speed { data["speed"] = speed }
        if let bearing { data["bearing"] = bearing }
        if let travelMode { data["travel_mode"] = travelMode }
        struct Response: Decodable { let published: Bool? }
        let response: Response = try await request("live", body: try JSONSerialization.data(withJSONObject: data))
        return response.published ?? true
    }

    func stopSharing(vehicleId: Int, sample: Int64) async throws {
        struct Response: Decodable { let ok: Bool }
        let body = try JSONSerialization.data(withJSONObject: ["vehicle_id": vehicleId, "sampled_ms": sample])
        let _: Response = try await request("live-stop", body: body)
    }

    func upload(_ draft: TripDraft, metrics: Bool) async throws {
        guard let vehicleId = draft.vehicleId,
              let start = Double(draft.start), let end = Double(draft.end),
              start.isFinite, end.isFinite, start >= 0, end >= start,
              !draft.purpose.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        else { throw MotorlogError("Choose a vehicle and enter a purpose and valid odometer readings.") }
        var fields: [String: Any] = [
            "vehicle_id": vehicleId, "trip_date": draft.date, "purpose": draft.purpose, "notes": draft.notes,
            "start_odometer": String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), start),
            "end_odometer": String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), end)
        ]
        if let driverId = draft.driverId { fields["driver_id"] = driverId }
        if !draft.points.isEmpty {
            let points = try JSONSerialization.jsonObject(with: JSONEncoder().encode(draft.points))
            if metrics {
                var route = ["points": points]
                if let first = draft.points.first, let last = draft.points.last { route["duration_ms"] = last.time - first.time }
                if let maxSpeed = draft.maxSpeed { route["max_speed_mps"] = maxSpeed }
                fields["route_points"] = route
            } else {
                fields["route_points"] = points
            }
        }
        let body = try JSONSerialization.data(withJSONObject: ["entity": "trip", "action": "create", "data": fields], options: .sortedKeys)
        let key = SHA256.hash(data: Data(draft.id.uuidString.utf8) + body).map { String(format: "%02x", $0) }.joined()
        struct Response: Decodable { let ok: Bool }
        let _: Response = try await request("save", body: body, key: key)
    }

    func liveZones() async throws -> LiveZoneState { try await request("live-zones") }

    func createZone(name: String, location: VehicleLocation, radius: Int) async throws {
        let data: [String: Any] = [
            "name": name, "latitude": location.latitude, "longitude": location.longitude, "radius_m": radius
        ]
        struct Response: Decodable { let ok: Bool }
        let _: Response = try await request("live-zones", body: JSONSerialization.data(withJSONObject: data))
    }

    func liveMap(vehicleId: Int, orientation: String, rotation: Int) async throws -> String {
        struct Response: Decodable { let html: String }
        let response: Response = try await request("live-map", query: [
            URLQueryItem(name: "format", value: "json"),
            URLQueryItem(name: "vehicle_id", value: String(vehicleId)),
            URLQueryItem(name: "orientation", value: orientation),
            URLQueryItem(name: "rotation", value: String(rotation))
        ])
        return response.html
    }

    func tripURL(_ id: Int) -> URL? {
        var components = URLComponents(url: site.appendingPathComponent("index.php"), resolvingAgainstBaseURL: false)
        components?.queryItems = [URLQueryItem(name: "r", value: "trip-view"), URLQueryItem(name: "id", value: String(id))]
        return components?.url
    }

    private func request<T: Decodable>(_ route: String, body: Data? = nil, key: String? = nil, query: [URLQueryItem] = []) async throws -> T {
        var components = URLComponents(url: site.appendingPathComponent("index.php"), resolvingAgainstBaseURL: false)
        components?.queryItems = [URLQueryItem(name: "r", value: route)] + query
        guard let url = components?.url else { throw MotorlogError("Invalid Motorlog address.") }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12)
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            request.httpMethod = "POST"
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            if let key { request.setValue(key, forHTTPHeaderField: "Idempotency-Key") }
        }
        let (data, response) = try await URLSession.shared.data(for: request, delegate: NoRedirects.shared)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            let error = try? JSONDecoder().decode(APIError.self, from: data)
            throw MotorlogError(error?.message ?? "Motorlog returned HTTP \(status).")
        }
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        return try decoder.decode(T.self, from: data)
    }
}

private struct APIError: Decodable { let message: String }

private final class NoRedirects: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    static let shared = NoRedirects()

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

enum TokenStore {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "VehicleTripLogger.Motorlog",
        kSecAttrAccount as String: "connection"
    ]

    static func read() -> String {
        var request = query
        request[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(request as CFDictionary, &item) == errSecSuccess, let data = item as? Data
        else { return "" }
        return String(decoding: data, as: UTF8.self)
    }

    static func clear() { SecItemDelete(query as CFDictionary) }

    static func save(_ token: String) throws {
        let data = Data(token.utf8)
        let status = SecItemUpdate(query as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecSuccess { return }
        guard status == errSecItemNotFound else { throw MotorlogError("Could not update the saved token.") }
        var item = query
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { throw MotorlogError("Could not save the token.") }
    }

    static func clear() {
        SecItemDelete(query as CFDictionary)
    }
}
