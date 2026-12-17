import AppKit
import ApplicationServices
import CoreAudio
import AudioToolbox
import CoreImage

typealias Message = [String: Any]
private let needAccess = ["error": "请在 Mac 的「隐私与安全性 → 辅助功能」授权 Mac Pen Helper。"]

func attribute(_ element: AXUIElement, _ name: String) -> CFTypeRef? {
    var value: CFTypeRef?
    return AXUIElementCopyAttributeValue(element, name as CFString, &value) == .success ? value : nil
}

func focusedTextField() -> Bool {
    guard AXIsProcessTrusted(), let app = NSWorkspace.shared.frontmostApplication else { return false }
    let root = AXUIElementCreateApplication(app.processIdentifier)
    AXUIElementSetMessagingTimeout(root, 0.25)
    guard let raw = attribute(root, kAXFocusedUIElementAttribute), CFGetTypeID(raw) == AXUIElementGetTypeID() else { return false }
    let field = raw as! AXUIElement
    guard let role = attribute(field, kAXRoleAttribute) as? String,
          (attribute(field, kAXSubroleAttribute) as? String) != kAXSecureTextFieldSubrole,
          [kAXTextFieldRole, kAXTextAreaRole, kAXComboBoxRole].contains(role) else { return false }
    var writable: DarwinBoolean = false
    return AXUIElementIsAttributeSettable(field, kAXValueAttribute as CFString, &writable) == .success && writable.boolValue
}

func windowRect(_ element: AXUIElement) -> CGRect? {
    guard let pos = attribute(element, kAXPositionAttribute), CFGetTypeID(pos) == AXValueGetTypeID(),
          let dim = attribute(element, kAXSizeAttribute), CFGetTypeID(dim) == AXValueGetTypeID() else { return nil }
    var p = CGPoint.zero
    var size = CGSize.zero
    guard AXValueGetValue(pos as! AXValue, .cgPoint, &p), AXValueGetValue(dim as! AXValue, .cgSize, &size) else { return nil }
    return CGRect(origin: p, size: size)
}

func deviceVolume(set: Int? = nil) -> Int? {
    let main = kAudioObjectPropertyElementMain
    var output = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice, mScope: kAudioObjectPropertyScopeGlobal, mElement: main)
    var device: AudioDeviceID = 0
    var bytes = UInt32(MemoryLayout<AudioDeviceID>.size)
    guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &output, 0, nil, &bytes, &device) == noErr else { return nil }
    var volume = AudioObjectPropertyAddress(mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume, mScope: kAudioDevicePropertyScopeOutput, mElement: main)
    var scalar: Float32 = 0
    bytes = UInt32(MemoryLayout<Float32>.size)
    if let set {
        scalar = Float32(max(0, min(100, set))) / 100
        guard AudioObjectSetPropertyData(device, &volume, 0, nil, bytes, &scalar) == noErr else { return nil }
    }
    guard AudioObjectGetPropertyData(device, &volume, 0, nil, &bytes, &scalar) == noErr else { return nil }
    return Int((scalar * 100).rounded())
}

final class Helper: NSObject, NSApplicationDelegate {
    private let status = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
    private var process: Process?
    private var writer: FileHandle?
    private var code: String?
    private var pairingWindow: NSWindow?
    private var resume: Bool {
        get { UserDefaults.standard.bool(forKey: "resumePairedService") }
        set { UserDefaults.standard.set(newValue, forKey: "resumePairedService") }
    }
    private var folder: URL?
    private var apps = [String: URL]()
    private var windows = [String: (NSRunningApplication, AXUIElement)]()

    func applicationDidFinishLaunching(_ notification: Notification) {
        status.button?.title = "Pen"
        render()
        if resume { launch(automatic: true) } else { start() }
    }

    func render() {
        let menu = NSMenu()
        func item(_ label: String, _ selector: Selector?) {
            let item = menu.addItem(withTitle: label, action: selector, keyEquivalent: "")
            item.target = self
        }
        item(code == nil ? "尚未开启连接" : "正在监听 TCP 57682", nil)
        if code != nil {
            item("显示配对码…", #selector(showCode))
            item("暂停服务并关闭自动连接", #selector(pauseService))
        } else {
            item("开启连接…", #selector(start))
        }
        menu.addItem(.separator())
        item("撤销所有配对并停止…", #selector(revokePairing))
        item(folder.map { "共享 · " + $0.lastPathComponent } ?? "未共享文件夹", nil)
        item("选择共享文件夹…", #selector(selectFolder))
        if folder != nil { item("取消文件共享", #selector(clearFolder)) }
        item("请求辅助功能权限", #selector(access))
        menu.addItem(.separator())
        item("退出", #selector(quit))
        status.menu = menu
    }

    @objc func access() {
        let prompt = kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String
        _ = AXIsProcessTrustedWithOptions([prompt:true] as CFDictionary)
    }

    @objc func selectFolder() {
        let panel = NSOpenPanel()
        panel.canChooseFiles = false
        panel.canChooseDirectories = true
        panel.allowsMultipleSelection = false
        panel.message = "仅选择专用交换目录。已配对的手机可读取、上传及重命名其中的文件。重新开启后，已配对设备可访问新目录。"
        panel.begin { [weak self] result in
            guard let self, result == .OK, let url = panel.url else { return }
            let resolved = url.resolvingSymlinksInPath()
            guard resolved.path != "/", resolved.path != NSHomeDirectory() else { warn("请选择专用子目录"); return }
            stop()
            folder = resolved
            render()
            start()
        }
    }

    @objc func clearFolder() { pauseService(); folder = nil; render() }
    @objc func pauseService() {
        resume = false
        stop()
    }
    @objc func revokePairing() {
        let alert = NSAlert()
        alert.messageText = "撤销所有设备的配对？"
        alert.informativeText = "将删除钥匙串中的配对凭据并停止服务。下次开启时须使用新码配对。"
        alert.addButton(withTitle: "取消")
        alert.addButton(withTitle: "撤销所有配对")
        NSApp.activate(ignoringOtherApps: true)
        guard alert.runModal() == .alertSecondButtonReturn else { return }
        pauseService()
        do { try PairingStore.revoke() } catch { warn("服务已暂停，但钥匙串删除失败，请重试。") }
    }
    @objc func quit() { stop(); NSApp.terminate(nil) }
    func applicationWillTerminate(_ notification: Notification) { stop() }

    func warn(_ text: String) {
        let alert = NSAlert()
        alert.messageText = text
        NSApp.activate(ignoringOtherApps: true)
        alert.runModal()
    }

    @objc func showCode() {
        guard let code else { return }
        NSApp.activate(ignoringOtherApps: true)
        if let window = pairingWindow {
            window.makeKeyAndOrderFront(nil)
            return
        }
        // Never nest an app-modal loop inside the main queue handling bridge replies.
        let window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 480, height: 455),
                              styleMask: [.titled, .closable], backing: .buffered, defer: false)
        window.title = "Mac Pen Remote 配对"
        window.isReleasedWhenClosed = false
        window.isExcludedFromWindowsMenu = true
        window.sharingType = .none
        let box = window.contentView!
        let title = NSTextField(labelWithString: "手机配对  ·  TCP 57682")
        title.font = .boldSystemFont(ofSize: 18)
        title.frame = NSRect(x: 24, y: 399, width: 432, height: 30)
        box.addSubview(title)
        let hint = NSTextField(wrappingLabelWithString: "凭据保存在本机钥匙串，重启后仍有效。持有码的设备可以控制此 Mac，请勿分享。可在 Pen 菜单撤销所有配对。")
        hint.frame = NSRect(x: 24, y: 350, width: 432, height: 46)
        box.addSubview(hint)
        let field = NSTextField(wrappingLabelWithString: code)
        field.isSelectable = true
        field.font = .monospacedSystemFont(ofSize: 13, weight: .medium)
        field.frame = NSRect(x: 26, y: 53, width: 428, height: 48)
        box.addSubview(field)
        if let filter = CIFilter(name: "CIQRCodeGenerator") {
            filter.setValue(Data(code.utf8), forKey: "inputMessage")
            if let image = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 5, y: 5)) {
                let rep = NSCIImageRep(ciImage: image)
                let qr = NSImage(size: rep.size)
                qr.addRepresentation(rep)
                let block = NSImageView(image: qr)
                block.frame = NSRect(x: 120, y: 108, width: 240, height: 240)
                box.addSubview(block)
            }
        }
        let button = NSButton(title: "关闭", target: self, action: #selector(closeCode))
        button.frame = NSRect(x: 362, y: 14, width: 96, height: 32)
        button.keyEquivalent = "\r"
        box.addSubview(button)
        pairingWindow = window
        window.center()
        window.makeKeyAndOrderFront(nil)
        window.makeFirstResponder(button)
    }

    @objc func closeCode() {
        pairingWindow?.close()
        pairingWindow = nil
    }

    @objc func stop() {
        closeCode()
        let previous = process
        process = nil
        code = nil
        apps.removeAll()
        windows.removeAll()
        try? writer?.close()
        writer = nil
        if previous?.isRunning == true { previous?.terminate() }
        render()
    }

    func write(_ value: Message) {
        guard var data = try? JSONSerialization.data(withJSONObject: value) else { stop(); return }
        data.append(10)
        do { try writer?.write(contentsOf: data) } catch { stop() }
    }

    @objc func start() { launch(automatic: false) }

    private func launch(automatic: Bool) {
        guard process == nil else { return }
        let saved: String?
        do { saved = try PairingStore.read() }
        catch { warn("无法读取钥匙串。请解锁钥匙串后在 Pen 菜单重新开启服务。"); return }
        if !automatic || saved == nil {
            let prompt = NSAlert()
            prompt.messageText = "允许手机连接这台 Mac？"
            prompt.informativeText = "服务将在所有网络接口监听 TCP 57682，凭据保存在本机钥匙串。登录后自动恢复，文件夹共享除外。配对设备可以启动应用、查看和聚焦窗口、调节音量及锁屏。仅在可信网络开启。" + (folder.map { "\n已配对设备将能访问 " + $0.path } ?? "\n当前未共享文件。")
            prompt.addButton(withTitle: saved == nil ? "开启并记住配对" : "恢复已配对设备")
            prompt.addButton(withTitle: "取消")
            NSApp.activate(ignoringOtherApps: true)
            guard prompt.runModal() == .alertFirstButtonReturn else { resume = false; return }
        }
        let child = Process()
        child.executableURL = Bundle.main.executableURL?.deletingLastPathComponent().appendingPathComponent("pen-bridge")
        let input = Pipe(), output = Pipe()
        child.standardInput = input
        child.standardOutput = output
        process = child
        writer = input.fileHandleForWriting
        child.terminationHandler = { [weak self] child in
            DispatchQueue.main.async {
                guard let self, child === self.process else { return }
                self.stop()
                self.warn("连接服务已停止，请检查端口和共享目录。")
            }
        }
        do { try child.run() } catch { stop(); warn(error.localizedDescription); return }
        write(["folder": folder?.path ?? "", "identity": saved ?? ""])
        DispatchQueue.global().async {
            var pending = Data()
            while true {
                let chunk = output.fileHandleForReading.availableData
                guard !chunk.isEmpty else { return }
                pending.append(chunk)
                while let newline = pending.firstIndex(of: 10) {
                    let line = Data(pending[..<newline])
                    pending.removeSubrange(...newline)
                    guard let message = try? JSONSerialization.jsonObject(with: line) as? Message else { return }
                    DispatchQueue.main.async {
                        guard child === self.process else { return }
                        if let code = message["pair"] as? String {
                            if saved == nil {
                                guard let identity = message["identity"] as? String, !identity.isEmpty else {
                                    self.stop()
                                    self.warn("未收到配对凭据，已停止服务。")
                                    return
                                }
                                do { try PairingStore.create(identity) }
                                catch {
                                    self.stop()
                                    self.warn("无法将配对保存到钥匙串，已停止服务。")
                                    return
                                }
                            }
                            self.resume = true
                            self.code = code
                            self.render()
                            if saved == nil { self.showCode() }
                        } else if let error = message["error"] as? String {
                            self.stop()
                            self.warn(error)
                        } else {
                            self.write(self.respond(message))
                        }
                    }
                }
            }
        }
    }

    private func respond(_ request: Message) -> Message {
        let id = request["id"] as? String ?? ""
        let workspace = NSWorkspace.shared
        let running = workspace.runningApplications.filter { $0.activationPolicy == .regular && !$0.isTerminated }
        switch request["action"] as? String {
        case "status":
            return ["editable":focusedTextField(), "access":AXIsProcessTrusted(), "volume":deviceVolume() ?? -1, "shared":folder != nil]
        case "apps":
            apps.removeAll()
            let active = Set(running.compactMap { $0.bundleURL?.standardizedFileURL })
            var candidates = active
            for dir in ["/Applications","/System/Applications","/System/Applications/Utilities","/Applications/Utilities"] {
                if let urls = try? FileManager.default.contentsOfDirectory(at: URL(fileURLWithPath: dir), includingPropertiesForKeys: nil, options: .skipsHiddenFiles) {
                    candidates.formUnion(urls.filter { $0.pathExtension == "app" }.map { $0.standardizedFileURL })
                }
            }
            var rows = [Message]()
            for url in candidates where url != Bundle.main.bundleURL {
                let key = UUID().uuidString
                apps[key] = url
                rows.append(["id":key, "name":url.deletingPathExtension().lastPathComponent, "running":active.contains(url)])
            }
            return ["apps":rows]
        case "launch":
            guard let url = apps[id] else { return ["error":"请刷新应用列表"] }
            if let app = running.first(where: { $0.bundleURL?.standardizedFileURL == url }) {
                app.unhide()
                app.activate(options: [])
            } else {
                workspace.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, _ in }
            }
            return [:]
        case "windows":
            guard AXIsProcessTrusted() else { return needAccess }
            windows.removeAll()
            var rows = [Message]()
            for app in running {
                let root = AXUIElementCreateApplication(app.processIdentifier)
                AXUIElementSetMessagingTimeout(root, 0.25)
                guard let list = attribute(root, kAXWindowsAttribute) as? [AXUIElement] else { continue }
                for window in list {
                    guard let frame = windowRect(window), frame.width > 0, frame.height > 0 else { continue }
                    let key = UUID().uuidString
                    windows[key] = (app,window)
                    let title = attribute(window, kAXTitleAttribute) as? String ?? ""
                    var row: Message = ["name":(app.localizedName ?? "") + " · " + title.prefix(180), "id":key]
                    for screen in NSScreen.screens {
                        guard let number = screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber else {continue}
                        let bounds = CGDisplayBounds(number.uint32Value)
                        if bounds.contains(CGPoint(x:frame.midX, y:frame.midY)) {
                            row["x"] = (frame.midX - bounds.minX) / bounds.width
                            row["y"] = (frame.midY - bounds.minY) / bounds.height
                            row["w"] = frame.width / bounds.width
                            row["h"] = frame.height / bounds.height
                            row["aspect"] = bounds.width / bounds.height
                            row["display"] = number.uint32Value
                            break
                        }
                    }
                    rows.append(row)
                }
            }
            return ["windows":rows]
        case "focus":
            guard let (app,window) = windows[id], !app.isTerminated else { return ["error":"请刷新窗口列表"] }
            app.unhide()
            app.activate(options: [])
            _ = AXUIElementSetAttributeValue(window, kAXMinimizedAttribute as CFString, kCFBooleanFalse)
            guard AXUIElementPerformAction(window, kAXRaiseAction as CFString) == .success else { return ["error":"无法聚焦窗口"] }
            return [:]
        case "volume":
            guard let v = deviceVolume(set: request["value"] as? Int) else { return ["error":"当前音频输出不支持调节"] }
            return ["volume":v]
        case "lock":
            guard AXIsProcessTrusted() else { return needAccess }
            for down in [true,false] {
                guard let event = CGEvent(keyboardEventSource: nil, virtualKey: 12, keyDown: down) else { return ["error":"无法发送锁屏快捷键"] }
                event.flags = [.maskCommand,.maskControl]
                event.post(tap:.cghidEventTap)
            }
            return [:]
        default: return ["error":"未知操作"]
        }
    }
}

let app = NSApplication.shared
let delegate = Helper()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
