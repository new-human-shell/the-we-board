# We Board on iOS

This first pass provides an English (US) keyboard extension and an app for matching your previous setup. It requires iOS 16 or later.

On first launch, choose Apple Keyboard, Gboard or Samsung Keyboard, or import an existing We Board settings file. Each profile offers editable starting values because iOS keeps other keyboards’ private preferences isolated. Review and save, or skip to start with the Apple profile. To come back later, open the We Board app again.

To enable the keyboard, open **Settings → General → Keyboard → Keyboards → Add New Keyboard → We Board**. Hold the globe to switch. Reopen the keyboard after changing settings.

- The first two suggestions combine the iPhone’s on-device text checker with We Board’s offline word and phrase lists. The last two words help rank completions, even when a thumb slips. Try `see you tmo` for `tomorrow`. The third spot can show a personal shortcut or a bundled cross-script match. Tap the chevron to open the full scrollable list. Try `girl` for 𒊩 and 女, or `nihao` for 你好.
- In **Edit settings and shortcuts → Suggestion languages**, tap a cell or an entire row or column, then return and save. Try `g` → ㄱ, `ga` → 가, `han` → 한 and `hangul` → 한글. Hangul completions include longer matches in the chevron. Early Proto-Sinaitic pictures insert Egyptian Unicode mnemonics.
- Tapping an English suggestion adds a space at the end of the field. An immediately typed punctuation mark takes its place. Tapping a shortcut inserts its exact output.
- Space or punctuation accepts a confident correction, including a missed apostrophe (`dont` → `don't`) or space (`goodmorning` → `good morning`). Short forms such as `omw` and `pls` expand only when tapped. Press Backspace immediately to restore your spelling, then type a space to keep it. Personal shortcuts only expand when tapped.
- Add personal shortcuts in the app, one per line, such as `girl=𒊩`. Use the same keyword again for another option. Turn on **Use iOS text shortcuts** to include available [iOS shortcut pairs](https://developer.apple.com/documentation/uikit/uilexicon). The extension uses these in memory only.
- Export and import `weboard-settings-v1` JSON between Android and iOS. The shared switches cover auto-capitalization, auto-correction, suggestions, haptics, number row, double-space period and character preview. Import preserves omitted switches and personal shortcuts. It skips unsupported Android options including languages, sound and glide typing.
- Feedback depends on iOS and the device. The extension uses the [restricted keyboard sandbox](https://developer.apple.com/documentation/uikit/configuring-open-access-for-a-custom-keyboard) and reads settings from its App Group. It does not request Full Access or store typed text.

## Build and check

From this directory on macOS with Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen) installed, run

```sh
./test.sh
xcodegen generate
xcodebuild -project WeBoard.xcodeproj -scheme WeBoard -configuration Debug \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

The portable tests use Swift and Foundation. They also run on Linux. Normal builds check the embedded resources in both device packages. Run **We Board for iOS** from Actions with `full_tests` selected for the Swift tests and simulator build. That run leaves the published packages untouched.

### Install on a real iPhone from Linux

The COO page has a native device IPA for personal signing. An iPhone on iOS 16 or newer can run it with a free Apple Account while paid enrollment is pending.

1. On Linux, install [iloader](https://iloader.app/) and your distribution's `usbmuxd` package. On the iPhone, install **LocalDevVPN** using the link in the [SideStore prerequisites](https://docs.sidestore.io/docs/installation/prerequisites).
2. Unlock the iPhone, connect it to Linux over USB and tap **Trust**. In iloader, sign in with the tester's Apple Account, select the iPhone, then **Install SideStore (Stable)**.
3. On the phone, trust the developer under **Settings → General → VPN & Device Management**. Enable **Developer Mode** under **Privacy & Security** and restart when prompted. On Wi-Fi, connect LocalDevVPN, open SideStore, sign in with the same account and tap the **7 DAYS** counter beside SideStore once. [SideStore setup](https://docs.sidestore.io/docs/installation/install)
4. Download the [We Board personal-signing IPA](https://ld0.org/yhwh/ios/we-board-personal.ipa) to Files on the iPhone. Open **SideStore → My Apps → +**, choose the file, and keep the keyboard extension if asked. Open We Board to save settings, then add it under **Settings → General → Keyboard → Keyboards → Add New Keyboard**. In Notes, select We Board with the globe and try `teh`. To check shared settings, save a shortcut in the We Board app and try it in Notes.

Install new COO builds the same way using the same account. Free signing lasts seven days. Use **Refresh All** in SideStore on Wi-Fi with LocalDevVPN connected before expiry. You can refresh on the phone after the initial pairing.

On macOS, you can also run from source. Set `WEBOARD_ID` in `project.yml` to your own unique bundle ID, regenerate the Xcode project, and choose the same Personal Team and automatic signing for both targets. Connect and trust the iPhone, select it as the destination and press **Run**. [Apple's device setup](https://developer.apple.com/documentation/xcode/running-your-app-on-simulated-or-physical-devices)

For device builds, set `WEBOARD_ID` in `project.yml` to a bundle identifier controlled by the signing team before generating the project. Register the matching App Group `group.<WEBOARD_ID>` and enable it for both the app and its `.keyboard` extension. Open the generated project and choose the same signing team for both targets.

On a device, check first launch and cancellation, import a file with a disabled number row, save, switch keyboards and verify the row disappears. Add a personal shortcut and check it beside ordinary suggestions. Confirm correction and backspace, check globe switching, and test a password and email field for suppressed suggestions.


## Agent workshop

Open Connect agent in the container app to add tools, custom key rows and keyboard settings. You can preview a request, install it, turn individual snippets off, restore a version or move snippets with a JSON export. The app uses browser sign-in and stores credentials in its own Keychain. The keyboard extension reads the applied settings from the App Group when opened. It has no account bridge. Text from another app and the keyboard's personal shortcuts stay out of agent requests.

## GPT dictation

Tap the microphone in the We Board app and speak. Recording continues through pauses until you tap Stop. The app keeps the complete original recording locally, transcribes it in short sections with Apple Speech, then sends the recognized words to your connected ChatGPT account for cleanup. Return to your text field and tap **Insert dictation** on the We Board keyboard.

If a call interrupts recording or the app goes into the background, the audio is saved for an explicit retry. **Saved dictation** lets you export the original audio or transcribe it again, including after text has been inserted. Deleting the draft also deletes its recording.

iOS reserves microphone capture for the containing app. The custom keyboard reads the latest saved text from its App Group, works without Full Access, and leaves the native iOS dictation button available on supported devices.
