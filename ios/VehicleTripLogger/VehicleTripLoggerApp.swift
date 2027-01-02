import CoreLocation
import CoreMotion
import SwiftUI
import WebKit
import UserNotifications

@main
@MainActor
struct VehicleTripLoggerApp: App {
    @StateObject private var model = LoggerModel()
    @UIApplicationDelegateAdaptor(ZoneNotificationDelegate.self) private var notifications

    var body: some Scene {
        WindowGroup {
            LoggerScreen(model: model)
                .tint(Color(red: 0.75, green: 0.09, blue: 0.18))
                .preferredColorScheme(.dark)
                .task { if !model.token.isEmpty { await model.connect() } }
        }
    }
}

private final class ZoneNotificationDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }
}

@MainActor
final class LoggerModel: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published var address = UserDefaults.standard.string(forKey: "motorlog.site") ?? ""
    @Published var token = TokenStore.read()
    @Published var username = ""
    @Published var password = ""
    @Published var workspace: Workspace?
    @Published var draft: TripDraft {
        didSet { UserDefaults.standard.set(try? JSONEncoder().encode(draft), forKey: "trip.draft") }
    }
    @Published var status = ""
    @Published var shareLive = false
    @Published var recording = false
    @Published private(set) var backgroundVehicle: Int?
    @Published private(set) var stopFeedback = ""
    @Published var busy = false
    @Published var locations: [VehicleLocation] = []
    @Published private(set) var zones: LiveZoneState?
    @Published var liveStatus = ""
    @Published var appUpdate: MobileUpdate?
    @Published var appInstallURL: URL?
    @Published var updateMessage = ""
    private(set) var api: MotorlogAPI?
    private let gps = CLLocationManager()
    private let motion = CMMotionActivityManager()
    private var motionActive = false
    private var detectedTravelMode: String?
    private var gpsTravelMode: String?
    private var candidateMode: String?
    private var candidateSince = Date.distantPast

    private func startMotionDetection() {
        guard !motionActive, CMMotionActivityManager.isActivityAvailable() else { return }
        motionActive = true
        motion.startActivityUpdates(to: .main) { [weak self] activity in
            guard let activity, activity.confidence != .low else { return }
            MainActor.assumeIsolated {
                guard let self, self.motionActive else { return }
                if activity.automotive { self.detectedTravelMode = "vehicle" }
                else if activity.walking || activity.running { self.detectedTravelMode = "walking" }
                else if activity.cycling { self.detectedTravelMode = "cycling" }
            }
        }
    }

    private func stopMotionDetection() {
        motion.stopActivityUpdates()
        motionActive = false
        detectedTravelMode = nil
        gpsTravelMode = nil
        candidateMode = nil
    }

    private func observeTravelMode(_ location: CLLocation) {
        let mode: String?
        if !(0...1).contains(location.speedAccuracy) { mode = nil }
        else if location.speed >= 5 { mode = "vehicle" }
        else if (0.6...2.4).contains(location.speed) { mode = "walking" }
        else { mode = nil }

        if candidateMode != mode || location.timestamp < candidateSince {
            candidateMode = mode
            candidateSince = location.timestamp
        } else if let mode, location.timestamp.timeIntervalSince(candidateSince) >= (mode == "walking" ? 12 : 4) {
            gpsTravelMode = mode
        }
    }
    private var lastShared: GPSPoint?
    private var pendingShare: Task<Void, Never>?
    private var lastShareAttempt: Date?
    private var recordingVehicle: Int?
    private var latestFix: GPSPoint?
    private var stopping = false

    override init() {
        draft = UserDefaults.standard.data(forKey: "trip.draft")
            .flatMap { try? JSONDecoder().decode(TripDraft.self, from: $0) } ?? TripDraft()
        super.init()
        gps.delegate = self
        gps.desiredAccuracy = kCLLocationAccuracyBest
        gps.allowsBackgroundLocationUpdates = true
        gps.showsBackgroundLocationIndicator = true
        gps.pausesLocationUpdatesAutomatically = false
        gps.activityType = .automotiveNavigation
    }

    func connect() async {
        guard !busy, !recording, backgroundVehicle == nil else { return }
        busy = true
        defer { busy = false }
        do {
            let session: String
            if username.isEmpty { session = token }
            else { session = try await MotorlogAPI(address: address).signIn(username: username, password: password) }
            let client = try MotorlogAPI(address: address, token: session)
            let state = try await client.workspace()
            guard state.actor.mobileSession == true else {
                throw MotorlogError("Sign in with your Motorlog username and password to activate your mobile assignment.")
            }
            guard let assignment = state.mobileAssignment else {
                throw MotorlogError("Ask your administrator to link an active driver and assign exactly one vehicle.")
            }
            let oldSite = UserDefaults.standard.string(forKey: "trip.draftSite") ?? UserDefaults.standard.string(forKey: "motorlog.site")
            if let oldSite, oldSite != client.site.absoluteString,
               !draft.points.isEmpty || !draft.purpose.isEmpty || !draft.end.isEmpty {
                throw MotorlogError("Save or discard the current trip before changing workspaces.")
            }
            let hasDraft = !draft.points.isEmpty || !draft.purpose.isEmpty || !draft.end.isEmpty
            if hasDraft && ((draft.vehicleId != nil && draft.vehicleId != assignment.vehicleId) ||
                            (draft.driverId != nil && draft.driverId != assignment.driverId)) {
                throw MotorlogError("Discard the previous assignment’s trip draft before switching accounts.")
            }
            try TokenStore.save(session)
            token = session
            username = ""
            password = ""
            address = client.site.absoluteString
            UserDefaults.standard.set(address, forKey: "motorlog.site")
            UserDefaults.standard.set(address, forKey: "trip.draftSite")
            api = client
            workspace = state
            zones = nil
            let preferences = UserDefaults.standard
            let savedVehicle = preferences.integer(forKey: "live.vehicle")
            if preferences.string(forKey: "live.site") == address, state.liveTracking == true,
               assignment.vehicleId == savedVehicle,
               [.authorizedAlways, .authorizedWhenInUse].contains(gps.authorizationStatus) {
                startBackgroundSharing(vehicle: savedVehicle)
            }
            if draft.date.isEmpty { draft.date = state.today }
            if draft.vehicleId != assignment.vehicleId || draft.driverId != assignment.driverId {
                if !hasDraft { chooseVehicle(assignment.vehicleId) }
                else { draft.vehicleId = assignment.vehicleId }
                draft.driverId = assignment.driverId
            }
            status = "Connected as \(state.actor.displayName)."
            await checkUpdates(automatic: true)
        } catch { status = error.localizedDescription }
    }

    func resetLogin() {
        guard !busy, !recording else { return }
        if backgroundVehicle != nil { toggleBackgroundSharing() }
        if let savedSite = UserDefaults.standard.string(forKey: "motorlog.site") {
            UserDefaults.standard.set(savedSite, forKey: "trip.draftSite")
        }
        UserDefaults.standard.removeObject(forKey: "motorlog.site")
        UserDefaults.standard.removeObject(forKey: "live.vehicle")
        UserDefaults.standard.removeObject(forKey: "live.site")
        TokenStore.clear()
        address = ""
        username = ""
        password = ""
        token = ""
        api = nil
        workspace = nil
        locations = []
        zones = nil
        status = "Saved login cleared."
    }

    private func chooseVehicle(_ id: Int?) {
        draft.vehicleId = id
        if let vehicle = workspace?.vehicles.first(where: { $0.id == id }) {
            draft.start = String(vehicle.currentOdometer)
        }
    }

    func toggleBackgroundSharing() {
        guard !recording, !stopping else { return }
        if let id = backgroundVehicle {
            backgroundVehicle = nil
            UserDefaults.standard.removeObject(forKey: "live.vehicle")
            UserDefaults.standard.removeObject(forKey: "live.site")
            gps.stopUpdatingLocation()
            finishSharing(vehicle: id)
            status = "Background sharing is off."
            return
        }
        guard workspace?.liveTracking == true, let id = draft.vehicleId,
              workspace?.vehicles.contains(where: { $0.id == id }) == true else { return }
        guard gps.authorizationStatus != .denied, gps.authorizationStatus != .restricted else {
            status = "Allow location access in iOS Settings to share in the background."
            return
        }
        UserDefaults.standard.set(id, forKey: "live.vehicle")
        UserDefaults.standard.set(address, forKey: "live.site")
        startBackgroundSharing(vehicle: id)
    }

    private func startBackgroundSharing(vehicle: Int) {
        backgroundVehicle = vehicle
        startMotionDetection()
        lastShareAttempt = nil
        status = "Waiting for GPS to share in the background."
        if gps.authorizationStatus == .notDetermined { gps.requestWhenInUseAuthorization() }
        else { gps.startUpdatingLocation() }
    }

    var estimatedEnd: String? {
        guard draft.points.count >= 2, let start = Double(draft.start), start.isFinite, start >= 0 else { return nil }
        let meters = zip(draft.points, draft.points.dropFirst()).reduce(0.0) { total, pair in
            let from = CLLocation(latitude: pair.0.lat, longitude: pair.0.lon)
            let to = CLLocation(latitude: pair.1.lat, longitude: pair.1.lon)
            return total + from.distance(from: to)
        }
        let unitMeters = workspace?.settings.unit == "km" ? 1000.0 : 1609.344
        let rounded = (start + meters / unitMeters).rounded(.toNearestOrAwayFromZero)
        let reading = max(rounded, start.rounded(.up))
        return String(format: "%.0f", locale: Locale(identifier: "en_US_POSIX"), reading)
    }

    func startRecording() {
        guard !recording, !stopping, draft.points.count < 5_000, let id = draft.vehicleId, workspace?.vehicles.contains(where: { $0.id == id }) == true else {
            status = "Choose an assigned vehicle first."
            return
        }
        guard gps.authorizationStatus != .denied && gps.authorizationStatus != .restricted else {
            status = "Allow location access for Vehicle Trip Logger in iOS Settings."
            return
        }
        recordingVehicle = id
        latestFix = nil
        stopFeedback = ""
        if backgroundVehicle == nil {
            lastShared = nil
            lastShareAttempt = nil
        }
        recording = true
        if shareLive { startMotionDetection() }
        status = "Waiting for GPS…"
        if gps.authorizationStatus == .notDetermined { gps.requestWhenInUseAuthorization() }
        else { gps.startUpdatingLocation() }
    }

    func saveStop() {
        guard recording else { return }
        guard var point = latestFix,
              abs(Date().timeIntervalSince1970 - Double(point.time) / 1000) <= 10,
              draft.points.last.map({ point.time >= $0.time }) ?? true else {
            stopFeedback = "Waiting for a fresh GPS fix. Try again in a moment."
            return
        }
        point.stop = true
        if let last = draft.points.last, last.time == point.time {
            guard last.stop != true else {
                stopFeedback = "This GPS fix already has a saved stop."
                return
            }
            draft.points[draft.points.count - 1] = point
        } else {
            guard draft.points.count < 5_000 else {
                stopFeedback = "The route is full."
                return
            }
            draft.points.append(point)
        }
        stopFeedback = "Stop saved. Recording continues."
    }

    func stopRecording() {
        guard recording else { return }
        recording = false
        let vehicle = recordingVehicle
        recordingVehicle = nil
        status = "Recording stopped. Review the trip and upload when ready."
        if backgroundVehicle == nil {
            gps.stopUpdatingLocation()
            finishSharing(vehicle: vehicle)
        }
    }

    private func finishSharing(vehicle: Int?) {
        stopMotionDetection()
        let client = api
        let pending = pendingShare
        stopping = true
        Task {
            await pending?.value
            if let vehicle, let sample = lastShared?.time {
                try? await client?.stopSharing(vehicleId: vehicle, sample: sample)
            }
            lastShared = nil
            stopping = false
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard recording || backgroundVehicle != nil else { return }
        switch manager.authorizationStatus {
        case .authorizedAlways, .authorizedWhenInUse: manager.startUpdatingLocation()
        case .denied, .restricted:
            if let id = backgroundVehicle {
                backgroundVehicle = nil
                manager.stopUpdatingLocation()
                finishSharing(vehicle: id)
                recording = false
                recordingVehicle = nil
            } else {
                stopRecording()
            }
            status = "Location access is off. Enable it in iOS Settings to record a route."
        default: break
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard recording || backgroundVehicle != nil, let location = locations.last, location.horizontalAccuracy >= 0,
              abs(location.timestamp.timeIntervalSinceNow) < 30 else { return }
        let point = GPSPoint(lat: location.coordinate.latitude, lon: location.coordinate.longitude,
                             time: Int64(location.timestamp.timeIntervalSince1970 * 1000))
        let speed = (0...200).contains(location.speed) ? location.speed : nil
        observeTravelMode(location)
        if recording, draft.points.last.map({ point.time > $0.time }) ?? true {
            latestFix = point
            if let speed, speed > (draft.maxSpeed ?? -1) { draft.maxSpeed = speed }
            if draft.points.count < 5_000, draft.points.last.map({ point.time - $0.time >= 14_000 }) ?? true {
                draft.points.append(point)
            }
            if draft.points.count >= 5_000 {
                stopRecording()
                status = "Route limit reached. Save this trip to continue."
            }
        }
        guard let id = backgroundVehicle ?? (shareLive ? recordingVehicle : nil),
              let client = api, pendingShare == nil,
              lastShareAttempt.map({ Date().timeIntervalSince($0) >= 10 }) ?? true else { return }
        lastShareAttempt = Date()
        let bearing = (0..<360).contains(location.course) && (speed ?? 0) >= 1.5 ? location.course : nil
        let travelMode = detectedTravelMode ?? gpsTravelMode
        pendingShare = Task {
            defer { pendingShare = nil }
            do {
                if try await client.share(vehicleId: id, point: point, speed: speed, bearing: bearing, travelMode: travelMode) {
                    lastShared = point
                }
                await refreshZones(using: client)
                if recording { status = "Recording and sharing live location." }
                else if backgroundVehicle != nil { status = "Sharing location in the background." }
            } catch {
                if recording || backgroundVehicle != nil { status = "Live sharing will retry." }
            }
        }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        if recording || backgroundVehicle != nil { status = error.localizedDescription }
    }

    func upload() async {
        guard let client = api, !busy, !recording else { return }
        busy = true
        defer { busy = false }
        do {
            try await client.upload(draft, metrics: workspace?.tripMetrics == true)
            let selectedVehicle = draft.vehicleId
            let selectedDriver = draft.driverId
            draft = TripDraft()
            status = "Trip saved to Motorlog."
            if let fresh = try? await client.workspace() { workspace = fresh }
            draft.date = workspace?.today ?? ""
            draft.driverId = selectedDriver
            chooseVehicle(selectedVehicle)
        } catch { status = error.localizedDescription }
    }

    func discardDraft() {
        guard !recording else { return }
        let vehicle = draft.vehicleId
        draft = TripDraft(date: workspace?.today ?? "")
        chooseVehicle(vehicle)
    }

    func refreshZones(using client: MotorlogAPI) async {
        guard let state = try? await client.liveZones(), !Task.isCancelled,
              api?.site == client.site else { return }
        zones = state
        let preferences = UserDefaults.standard
        let key = "zone.last.\(client.site.absoluteString)"
        let newest = state.entries.first?.id ?? 0
        let previous = preferences.object(forKey: key) as? Int ?? newest
        preferences.set(max(previous, newest), forKey: key)
        for entry in state.entries.reversed() where entry.id > previous {
            let content = UNMutableNotificationContent()
            content.title = "Zone entry"
            content.body = entry.message
            content.sound = .default
            try? await UNUserNotificationCenter.current().add(
                UNNotificationRequest(identifier: "\(client.site.absoluteString)#zone-\(entry.id)", content: content, trigger: nil)
            )
        }
    }

    func refreshLive() async {
        guard let api else { return }
        do {
            locations = try await api.locations()
            liveStatus = locations.isEmpty ? "No vehicles are sharing a recent location." : ""
        } catch {
            if !Task.isCancelled {
                locations = []
                liveStatus = error.localizedDescription
            }
        }
    }

    func checkUpdates(automatic: Bool = false) async {
        guard let api else { return }
        do {
            let update = try await api.mobileUpdate()
            appUpdate = update.available ? update : nil
            appInstallURL = update.url
            if !automatic { updateMessage = update.message }
        } catch {
            if !automatic { updateMessage = error.localizedDescription }
        }
    }
}

private struct LoggerScreen: View {
    @ObservedObject var model: LoggerModel
    @State private var tab = 0
    @State private var confirmDiscard = false
    @State private var confirmDiscardAtSignIn = false
    @State private var liveVehicle: Int?
    @State private var orientation = "true"
    @State private var rotation = 0
    @State private var zoneName = ""
    @State private var zoneRadius = "150"
    @State private var zoneCooldown = "15"
    @State private var zoneMessage = ""
    @State private var savingZone = false

    var body: some View {
        TabView(selection: $tab) {
            NavigationStack { tripForm }
                .tabItem { Label("Trip", systemImage: "car") }.tag(0)
            NavigationStack { liveView }
                .tabItem { Label("Live", systemImage: "location") }.tag(1)
            NavigationStack { connection }
                .tabItem { Label("Settings", systemImage: "gear") }.tag(2)
        }
        .task(id: model.api?.site) {
            guard let api = model.api else { return }
            while !Task.isCancelled {
                await model.refreshZones(using: api)
                try? await Task.sleep(for: .seconds(5))
            }
        }
        .overlay(alignment: .top) {
            if let update = model.appUpdate, let url = update.url {
                Link("iOS update available · Open App Store", destination: url)
                    .font(.subheadline.weight(.semibold))
                    .padding(10).background(.black, in: Capsule())
            }
        }
    }

    private var tripForm: some View {
        Form {
            if let workspace = model.workspace, let assignment = workspace.mobileAssignment {
                Section("Vehicle and driver") {
                    LabeledContent("Driver", value: assignment.driverName)
                    LabeledContent("Vehicle", value: workspace.vehicles.first { $0.id == assignment.vehicleId }?.name ?? "")
                }
                Section("GPS route") {
                    Toggle("Share live location", isOn: $model.shareLive)
                        .disabled(model.recording || workspace.liveTracking != true || model.backgroundVehicle != nil)
                    Button(model.recording ? "Stop recording" : "Start recording") {
                        if model.recording { model.stopRecording() } else { model.startRecording() }
                    }.disabled(model.busy)
                    Text("\(model.draft.points.count) GPS samples").foregroundStyle(.secondary)
                    if model.recording {
                        Button("Save stop") { model.saveStop() }
                        if !model.stopFeedback.isEmpty { Text(model.stopFeedback) }
                    }
                    let stopCount = model.draft.points.filter { $0.stop == true }.count
                    if stopCount > 0 { Text("Saved stops: \(stopCount)") }
                    NavigationLink("View previous trips") { history(workspace) }
                    if model.backgroundVehicle != nil || workspace.liveTracking == true {
                        Button(model.backgroundVehicle == nil ? "Turn on background sharing" : "Turn off background sharing") {
                            model.toggleBackgroundSharing()
                        }.disabled(model.recording || (model.draft.vehicleId == nil && model.backgroundVehicle == nil))
                        if let id = model.backgroundVehicle {
                            Text("Background sharing is on for vehicle #\(id).")
                        }
                        Text("Background sharing sends the selected vehicle's location to Motorlog while the app is in the background or the screen is locked.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Section("Trip details") {
                    TextField("Date (YYYY-MM-DD)", text: $model.draft.date)
                    TextField("Purpose", text: $model.draft.purpose)
                    TextField("Start odometer (\(workspace.settings.unit))", text: $model.draft.start).keyboardType(.decimalPad)
                    TextField("End odometer (\(workspace.settings.unit))", text: $model.draft.end).keyboardType(.decimalPad)
                    if let estimate = model.estimatedEnd {
                        Button("Use GPS estimate (\(estimate) \(workspace.settings.unit))") {
                            model.draft.end = estimate
                        }
                    }
                    TextField("Notes", text: $model.draft.notes, axis: .vertical)
                    Button("Upload trip") { Task { await model.upload() } }.disabled(model.recording || model.busy)
                    Button("Discard draft", role: .destructive) { confirmDiscard = true }.disabled(model.recording || model.busy)
                }
                if let site = model.api?.site { Link("Open inspections in Motorlog", destination: site.withFragment("inspections")) }
            } else {
                Button("Connect to Motorlog") { tab = 2 }
            }
            if !model.status.isEmpty { Text(model.status).foregroundStyle(.secondary) }
        }
        .navigationTitle("Vehicle Trip Logger")
        .confirmationDialog("Discard this trip draft?", isPresented: $confirmDiscard, titleVisibility: .visible) {
            Button("Discard draft", role: .destructive) { model.discardDraft() }
        }
    }

    private func history(_ workspace: Workspace) -> some View {
        List(workspace.trips) { trip in
            VStack(alignment: .leading) {
                Text(trip.purpose)
                Text("\(trip.tripDate) · \(trip.distance.formatted()) \(workspace.settings.unit)").foregroundStyle(.secondary)
                if let url = model.api?.tripURL(trip.id) { Link("View trip map", destination: url) }
            }
        }.navigationTitle("Previous trips")
    }

    private var liveView: some View {
        let location = model.locations.first(where: { $0.vehicleId == liveVehicle }) ?? model.locations.first
        return List {
            if model.api == nil { Text("Connect to Motorlog to view live locations.") }
            if !model.liveStatus.isEmpty { Text(model.liveStatus) }
            if let state = model.zones {
                Section("Zone alerts") {
                    Button("Enable zone notifications") {
                        Task {
                            do {
                                let allowed = try await UNUserNotificationCenter.current()
                                    .requestAuthorization(options: [.alert, .sound])
                                zoneMessage = allowed ? "Zone notifications are on." : "Allow notifications in iOS Settings."
                            } catch {
                                zoneMessage = error.localizedDescription
                            }
                        }
                    }
                    ForEach(state.entries.prefix(5)) { Text($0.message) }
                    if !zoneMessage.isEmpty { Text(zoneMessage) }
                }
                if !state.zones.isEmpty {
                    Section("Zones") {
                        ForEach(state.zones) { Text("\($0.name) · \($0.radiusM) m") }
                    }
                }
            }
            if let location, let api = model.api {
                Picker("Vehicle", selection: Binding(
                    get: { location.vehicleId }, set: { liveVehicle = $0 }
                )) {
                    ForEach(model.locations) { item in
                        Text(model.workspace?.vehicles.first(where: { $0.id == item.vehicleId })?.name ?? "Vehicle #\(item.vehicleId)")
                            .tag(item.vehicleId)
                    }
                }
                Picker("Map orientation", selection: $orientation) {
                    Text("True north up").tag("true")
                    Text("Magnetic north up").tag("magnetic")
                    Text("Heading up").tag("heading")
                    Text("Manual rotation").tag("manual")
                }
                if orientation == "manual" {
                    Stepper("Rotation: \(rotation)°", value: $rotation, in: 0...355, step: 5)
                }
                MotorlogLiveMap(api: api, location: location, orientation: orientation, rotation: rotation)
                    .id(location.vehicleId)
                let km = model.workspace?.settings.unit == "km"
                let speed = location.speed.map { ($0 * (km ? 3.6 : 2.236936)).formatted(.number.precision(.fractionLength(1))) }
                VStack(alignment: .leading) {
                    Label(model.workspace?.vehicles.first(where: { $0.id == location.vehicleId })?.name ?? "Vehicle",
                          systemImage: location.travelMode == "vehicle" ? "car.fill" : location.travelMode == nil ? "location.fill" : "figure.walk")
                        .font(.headline)
                    Text(speed.map { "\($0) \(km ? "km/h" : "mph")" } ?? "Speed unavailable")
                    if let url = location.mapURL { Link("Open in Apple Maps", destination: url) }
                }
                if model.zones?.canCreate == true {
                    Section("Create a zone around this location") {
                        TextField("Zone name", text: $zoneName)
                        TextField("Radius (50–5,000 m)", text: $zoneRadius).keyboardType(.numberPad)
                        TextField("Alert cooldown (minutes)", text: $zoneCooldown).keyboardType(.numberPad)
                        Button("Create zone") {
                            guard let radius = Int(zoneRadius), (50...5000).contains(radius),
                                  let cooldown = Int(zoneCooldown), (0...1440).contains(cooldown) else { return }
                            let name = zoneName.trimmingCharacters(in: .whitespacesAndNewlines)
                            savingZone = true
                            Task {
                                defer { savingZone = false }
                                do {
                                    try await api.createZone(name: name, location: location, radius: radius, cooldown: cooldown)
                                    zoneName = ""
                                    zoneMessage = "Zone created."
                                    await model.refreshZones(using: api)
                                } catch { zoneMessage = error.localizedDescription }
                            }
                        }.disabled(savingZone || zoneName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                                   !(50...5000).contains(Int(zoneRadius) ?? 0) || !(0...1440).contains(Int(zoneCooldown) ?? -1))
                    }
                }
            }
        }
        .navigationTitle("Live view")
        .task(id: tab) {
            guard tab == 1 else { return }
            while !Task.isCancelled {
                await model.refreshLive()
                try? await Task.sleep(for: .seconds(5))
            }
        }
    }

    private var connection: some View {
        Form {
            Section("Motorlog connection") {
                TextField("HTTPS workspace address", text: $model.address).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                if model.workspace == nil {
                    TextField("Username", text: $model.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("Password", text: $model.password)
                    Button("Sign in") { Task { await model.connect() } }
                        .disabled(model.busy || model.username.isEmpty || model.password.isEmpty)
                    if !model.draft.points.isEmpty || !model.draft.purpose.isEmpty || !model.draft.end.isEmpty {
                        Button("Discard previous trip draft", role: .destructive) { confirmDiscardAtSignIn = true }
                    }
                }
                Button("Reset login info") { model.resetLogin() }.disabled(model.recording || model.busy)
                if !model.status.isEmpty { Text(model.status) }
            }
            if model.api != nil {
                Section("App updates") {
                    Button("Check for updates") { Task { await model.checkUpdates() } }
                    if let url = model.appInstallURL { Link("Open App Store or TestFlight", destination: url) }
                    if !model.updateMessage.isEmpty { Text(model.updateMessage) }
                }
            }
        }.navigationTitle("Settings")
            .confirmationDialog("Discard this trip draft?", isPresented: $confirmDiscardAtSignIn, titleVisibility: .visible) {
                Button("Discard draft", role: .destructive) { model.discardDraft() }
            }
    }
}

private extension URL {
    func withFragment(_ fragment: String) -> URL {
        var components = URLComponents(url: self, resolvingAgainstBaseURL: false)
        components?.fragment = fragment
        return components?.url ?? self
    }
}

private struct MotorlogLiveMap: View {
    let api: MotorlogAPI
    let location: VehicleLocation
    let orientation: String
    let rotation: Int
    @State private var html: String?
    @State private var error: String?

    var body: some View {
        Group {
            if let error { Text(error) }
            else if let html {
                LiveMapWebView(html: html, baseURL: api.site.appendingPathComponent("", isDirectory: true))
                    .frame(height: 340)
            } else { ProgressView("Loading map") }
        }
        .task(id: "\(location.sampledMs ?? 0)-\(orientation)-\(rotation)") {
            error = nil
            do {
                let document = try await api.liveMap(vehicleId: location.vehicleId, orientation: orientation, rotation: rotation)
                if !Task.isCancelled { html = document }
            } catch {
                if !Task.isCancelled { self.error = error.localizedDescription }
            }
        }
    }
}

private struct LiveMapWebView: UIViewRepresentable {
    let html: String
    let baseURL: URL

    final class Coordinator: NSObject, WKNavigationDelegate {
        var html: String?
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            decisionHandler(action.navigationType == .other ? .allow : .cancel)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        configuration.websiteDataStore = .nonPersistent()
        let view = WKWebView(frame: .zero, configuration: configuration)
        view.navigationDelegate = context.coordinator
        view.scrollView.isScrollEnabled = false
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        guard context.coordinator.html != html else { return }
        context.coordinator.html = html
        view.loadHTMLString(html, baseURL: baseURL)
    }
}
