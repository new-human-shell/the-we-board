# We Board on iOS

This first pass provides an English (US) keyboard extension and an app for matching your previous setup. It requires iOS 16 or later.

On first launch, choose Apple Keyboard, Gboard or Samsung Keyboard, or import an existing We Board settings file. Each profile offers editable starting values because iOS keeps other keyboards’ private preferences isolated. Review and save, or skip to start with the Apple profile. To come back later, open the We Board app again.

To enable the keyboard, open **Settings → General → Keyboard → Keyboards → Add New Keyboard → We Board**. Hold the globe to switch. Reopen the keyboard after changing settings.

- Type a word to see English corrections and completions. A space or punctuation accepts a close spelling correction. Backspace immediately to undo it.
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

The portable tests use Swift and Foundation. They also run on Linux. The macOS workflow builds the app and checks the embedded keyboard.

For device builds, set `WEBOARD_ID` in `project.yml` to a bundle identifier controlled by the signing team before generating the project. Register the matching App Group `group.<WEBOARD_ID>` and enable it for both the app and its `.keyboard` extension. Open the generated project and choose the same signing team for both targets.

On a device, check first launch and cancellation, import a file with a disabled number row, save, switch keyboards and verify the row disappears. Add a personal shortcut and check it beside ordinary suggestions. Confirm correction and backspace, check globe switching, and test a password and email field for suppressed suggestions.


## Agent workshop

Open Connect agent in the container app to add tools, custom key rows and keyboard settings. You can preview a request, install it, turn individual snippets off, restore a version or move snippets with a JSON export. The app uses browser sign-in and stores credentials in its own Keychain. The keyboard extension reads the applied settings from the App Group when opened. It has no account bridge. Text from another app and the keyboard's personal shortcuts stay out of agent requests.
