import SwiftUI
import WebKit
import UniformTypeIdentifiers

struct WorkshopScreen: UIViewControllerRepresentable {
    let onClose: () -> Void
    func makeUIViewController(context: Context) -> WorkshopController { WorkshopController(onClose: onClose) }
    func updateUIViewController(_ controller: WorkshopController, context: Context) {}
    static func dismantleUIViewController(_ controller: WorkshopController, coordinator: ()) {
        controller.disconnect()
    }
}

final class WorkshopController: UIViewController, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandlerWithReply, UIDocumentPickerDelegate {
    let onClose: () -> Void
    private let entry = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "Workshop")!
    private var web: WKWebView!
    private var plan: PlanBridge!
    private var importReply: ((Any?, String?) -> Void)?
    private var temporary: URL?

    init(onClose: @escaping () -> Void) {
        self.onClose = onClose
        super.init(nibName: nil, bundle: nil)
    }
    required init?(coder: NSCoder) { fatalError("Programmatic workshop") }

    override func viewDidLoad() {
        super.viewDidLoad()
        let config = WKWebViewConfiguration()
        config.userContentController.addScriptMessageHandler(self, contentWorld: .page, name: "workshop")
        web = WKWebView(frame: view.bounds, configuration: config)
        web.navigationDelegate = self
        web.uiDelegate = self
        web.autoresizingMask = [.flexibleWidth,.flexibleHeight]
        view.addSubview(web)
        plan = PlanBridge(appName: "We Board", presenter: self) { [weak self] detail in
            self?.web.callAsyncJavaScript("window.dispatchEvent(new CustomEvent('plan-result',{detail}));", arguments: ["detail":detail],
                in: nil, in: .page, completionHandler: nil)
        }
        web.loadFileURL(entry, allowingReadAccessTo: Bundle.main.resourceURL!)
    }
    func disconnect() {
        web?.configuration.userContentController.removeScriptMessageHandler(forName: "workshop", contentWorld: .page)
        web?.stopLoading()
        plan?.command("cancel", payload: "{}")
        cleanup()
    }
    private func trusted(_ frame: WKFrameInfo) -> Bool { frame.isMainFrame && frame.request.url?.standardizedFileURL == entry.standardizedFileURL }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        decisionHandler(action.targetFrame?.isMainFrame == true && action.request.url?.standardizedFileURL == entry.standardizedFileURL ? .allow : .cancel)
    }

    // A synchronous result lets the workshop roll back its transaction if the App Group write fails.
    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        guard trusted(frame), prompt == "weboard.apply", let raw = defaultText else { completionHandler(nil); return }
        do { try AppGroup.setLayer(raw); completionHandler("ok") }
        catch { completionHandler(error.localizedDescription) }
    }
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping (Any?, String?) -> Void) {
        guard trusted(message.frameInfo), let b = message.body as? [String:Any], let action = b["action"] as? String else { replyHandler(nil,"Invalid source."); return }
        do {
            switch action {
            case "plan":
                guard let op = b["op"] as? String, let payload = b["payload"] as? String, payload.utf8.count < 180000 else { throw SetupError.invalidFile }
                plan.command(op, payload: payload)
                replyHandler(true,nil)
            case "page":
                guard presentedViewController == nil, let html = b["html"] as? String, html.utf8.count <= 192000,
                      let title = b["title"] as? String else { throw SetupError.invalidFile }
                present(UINavigationController(rootViewController: FeaturePage(title:String(title.prefix(90)), html:html)), animated:true)
                replyHandler(true,nil)
            case "close": replyHandler(true,nil); onClose()
            case "import":
                guard presentedViewController == nil, importReply == nil else { throw SetupError.invalidFile }
                importReply = replyHandler
                let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.json], asCopy: true)
                picker.delegate=self; present(picker,animated:true)
            case "export":
                guard presentedViewController == nil, let text=b["contents"] as? String, text.utf8.count <= 1450000 else { throw SetupError.tooLarge }
                let dir=FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
                try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                let url=dir.appendingPathComponent("We-Board-snippets.json")
                do { try Data(text.utf8).write(to: url,options: [.atomic,.completeFileProtection]) }
                catch { try? FileManager.default.removeItem(at: dir); throw error }
                temporary=dir
                let picker=UIDocumentPickerViewController(forExporting:[url],asCopy:true)
                picker.delegate=self;present(picker,animated:true);replyHandler(true,nil)
            default: throw SetupError.invalidFile
            }
        } catch {replyHandler(nil,error.localizedDescription)}
    }

    private func cleanup() { if let temporary {try? FileManager.default.removeItem(at: temporary)};temporary=nil }
    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { cleanup();importReply?(nil,"Cancelled.");importReply=nil }
    func documentPicker(_ controller: UIDocumentPickerViewController,didPickDocumentsAt urls:[URL]) {
        cleanup()
        guard let reply=importReply else {return};importReply=nil
        guard let url=urls.first else {reply(nil,"Cancelled.");return}
        do {
            defer {try? FileManager.default.removeItem(at: url)}
            let count=try url.resourceValues(forKeys:[.fileSizeKey]).fileSize ?? Int.max
            guard count <= 1450000 else {throw SetupError.tooLarge}
            reply(try String(contentsOf:url,encoding:.utf8),nil)
        } catch {reply(nil,error.localizedDescription)}
    }
}
