# We Board

An Android keyboard with twelve layouts and a dictionary for typing
characters and phrases by keyword or reading. Open **We Board → Try it** to enable
the keyboard and choose it in Android. The gear opens settings.

## Setup and updates

Open **Import keyboard settings** on first launch or from Settings. Android can share
the selected keyboard, some language layouts and system typing preferences. Review
them alongside the proposed settings. Gboard, Samsung and Apple keep their own
private switches and typing history separate. Tap **Check Gboard settings** or
**Check Samsung Keyboard settings** when available, then return to the review to
match any private switches by hand.
Use **Export current settings** and **Import a file** to move supported options
between We Board installations, including the [first iOS keyboard](ios/README.md).
Export your keyword dictionary separately.

Android app changes on `master` build We Board. The site publisher signs successful
Android builds and refreshes the existing download. It updates the installation
previously labeled **We Board Preview** in place, keeping its local data. The
original 1.5 installation remains separate. For a local unsigned preview build,
run `./gradlew -PpreviewCode=103 :app:assembleRelease`.

In Actions, run **Android preview** with `full_tests` for dictionary, keyboard,
settings and lint tests. **Focused Android checks** runs the keyboard, dictation
or agent checks separately. The `[keyboard-test]`, `[dictation-test]` and
`[agent-test]` commit markers start those checks alongside the build.
Manual runs leave the published APK untouched.

## Typing

Tap the globe to advance through the keyboards. Hold Space or the globe to pick
one by name, manage languages or choose another system keyboard. Change the order
under **Languages**. The default order follows the phone's Gboard 18.8.4 setup.

| Keyboard | Try it |
| --- | --- |
| English (US) | Type or glide across letters. Backspace after a correction restores the word you typed. |
| עברית | Staggered Hebrew. Hold ש for marks and variants. |
| Ελληνικά | Hold vowel keys for tonos. |
| Русский | Hold е for ё and ь for ъ. |
| IPA Chart | Use the lower-left chart key to cycle consonants, vowels, other consonants and marks. |
| 简体中文 | Type `zhongguo` and press Space for 中国. |
| 日本語 | Type `nihongo` for にほんご and tap 日本語 to convert. |
| 한국어 | Type ㅎㅏㄴ for 한. Delete removes one stroke. |
| 粵語 | Type `neihou` for 你好 with Jyutping. |
| 繁體中文 | Type `zhongguo` and press Space for 中國. |
| IPA QWERTY | Shift changes letters into phonetic symbols. Hold for alternatives. |
| తెలుగు | Type త ఎ ల ఉ గ ఉ for తెలుగు. Vowels after consonants become vowel signs. |

English, Hebrew, Greek and Russian have offline suggestions and glide typing.
Telugu has suggestions. The keyboard uses its own [word lists](app/src/main/assets/licenses/typing.md)
and [conversion dictionaries](app/src/main/assets/licenses/conversion.md).
These links include the data sources, licenses and commands to rebuild them.

The default theme has dark keys, a number row, symbol hints, a blue return key
and a 150 ms hold. Swipe Space to move the cursor. Hold comma for emoji. Tap
with two thumbs in order and lift in either order. Change feedback and layout
in **Preferences**.

Keyboard vibration follows Android’s keyboard settings on supported devices.
Elsewhere, choose the system tick or set a duration in milliseconds.
Keys and toolbar controls, including Settings, give feedback on contact. Scrollable
items give feedback when selected. A recognized hold gives a second pulse, and
sliding across alternate characters or moving the cursor with Space gives lighter
ticks. Turn these off together under **Preferences → Keyboard vibration**.

Tap the four squares for more tools. Swipe the tools or tap a dot to change
pages. The pencil edits the toolbar. Move the floating keyboard by its handle
and tap the handle to dock. Select text before using the writing tools or
signboard. Open **Clipboard** to paste, pin or manage copied text. Password
fields suppress previews, conversion and prediction.

Writing tools change the case or spacing
of selected text. Translate opens Google Translate without sending editor text.
Scan text opens Google Lens if installed. The microphone opens We Board dictation. GIF and Sticker use Android's file picker in editors that accept
images. These tools depend on the receiving app and installed services.

## Dictation

Tap the microphone in an ordinary text field, speak, then tap Stop. With **Voice typing → Clean up dictation with ChatGPT** on and an account connected, the microphone records one continuous take, including pauses. After Stop, We Board transcribes the complete recording on the device and sends the words to ChatGPT for editing. It inserts the result at the cursor. Cleanup can use plan allowance or credits. With cleanup off or no account connected, the Android speech provider handles ordinary dictation.

If the keyboard closes, recording stops. Return to the field and choose **Retry saved recording** or **Insert saved dictation**. In **Settings → Voice typing**, you can copy the original transcript, export the audio as WAV, or delete a recording. A successful insertion clears the retry prompt. The most recent inserted recording stays available until the next successful take or the seven-day recovery limit. Private fields and fields that disallow dictation are excluded.

## Optional agent tools on Android

Choose **Apply with ChatGPT** to add a tool from a description. The app checks the reply before saving it. **Preview first** lets you try the result before installing it. Requests can use credits. A tool can add inputs, buttons, calculations and lists. It can only call actions the app supports. For a file list, choose a folder on your phone. The list stays local.

Open **My snippets** to edit a tool or use **Undo**. **Version history** keeps up to ten previous sets of tools on the device, depending on size and available space. **Export all** saves the current set and its values. Keep that file private. Use **Import** in the same app on another phone to restore it. The export omits older versions and sign-in details.

Open **Settings → Connect agent**. Try the math row or large keys example
offline, or sign in with ChatGPT and ask for a change such as “Add a row of
∑, ∫, ≈ and π keys, give me a navy Enter key and set hold time to 300 ms.”
After you apply the tool, open any normal text field. Disable
or remove the tool to restore the previous configuration. Regular settings
and exported keyboard profiles remain independent of tool overrides.

Try “Add a key labelled Hello that types Hello there! and a second row
with 👨‍👩‍👧 and ❤️. After connecting, rename Connect agent to Workshop,
with Talk to my agent in smaller text underneath.” The preview shows each
label and its literal output before applying. The keyboard keeps the last
three shortcut rows with at most ten keys per row. Labels can include up
to 12 Unicode code points and outputs up to 100. Keys can set relative
width, foreground and background. Older symbol strips remain independent.
Custom keys disappear in private, numeric and phone fields. Glyph support
depends on the device. Only a tap commits shortcut text, with no command
execution, automatic send, or clipboard access.

Use Edit on an installed snippet to revise it. Later title, subtitle, color
and size changes combine by setting and connection state. Return to
Settings to see the native buttons. Each change is checked against local
storage. Undo, reorder, toggle and export are available inside the editor.
Exported snippets include saved shortcuts and tool values, so keep them
private. Sign in separately on a new phone.

The app can also change colors, key shape, sizing,
hold delay and selected correction and gesture settings. JavaScript plugins run in an isolated worker.

Ask for a tool such as a scorekeeper, tracker or list with calculations.
These tools store records locally, support on-device actions and move with
your exported snippets. When a ChatGPT plan or app limit is reached, the
editor preserves your prompt, links to Usage settings and offers a manual
retry. Check credit spending settings before retrying.

The APK now requests Internet access for the optional sign-in and ChatGPT
requests in the tool editor. Review what you type into the agent prompt
before sending. The keyboard itself has no agent callbacks. Keystrokes,
editor contents, clipboard, dictionary, candidates and typing history are
not supplied to the agent. Foreground service permissions keep sign-in
alive during browser approval.

## We Board suggestions

On English (US), the first two suggestions show likely English corrections or
completions when available. The next slot offers the best dictionary mapping.
Open the chevron for the full list, including every matching script or personal
shortcut. Within the mappings, exact triggers come before prefix matches. To turn mappings off, go to **Settings → We Board →
Use We Board suggestions**. Try `nan` for 男,
`hi` or `nichi` for 日, `munus`, `girl`, or `woman` for 𒊩, or `sar` for 𒊬.
Tap a suggestion to insert it.
Exact personal mappings keep their literal spelling on Space by default.
**Typing & candidates → Space selects exact matches** turns on conversion with Space.
If only a built-in Hangul mapping shares the spelling, English autocorrect can still
supply spaces or an apostrophe. Try `im`, `thankyou` or `iloveyou`. Tap the Korean
result in the grid to choose it instead.

A word suggestion adds a space. Punctuation takes its place, and a habitual tap on
Space keeps just one space. Backspace after Space reopens the word for editing.
Backspace immediately after autocorrection restores your spelling. We Board leaves
that spelling alone if you repeat it while typing in the same field. This last
choice clears on a cursor move or field change and is never written to disk.

Try `I'm running` for **late**, `a few` for **minutes**, and `see you tomm` for
**tomorrow**. Short forms such as `pls` and `omw` expand only when tapped.
**Voice typing → Hide microphone while typing** is off by default. Existing choices are kept.
The tools button returns when you finish the word. All the sections below are under **We Board**.

## Suggestion languages

In **Suggestion languages**, use **ASCII to Hanzi**, **ASCII to Kanji** or **ASCII to Hangul** to switch an entire output script on or off. The grid also lets you toggle individual pairs or tap a row or column label to toggle a group. A partially enabled group turns fully on when tapped.

Use **Korean → Hangul** for romanized letters and syllables on English (US).
Try `g` → ㄱ, `a` → ㅏ or 아, `ga` → 가, `han` → 한, `geul` → 글,
`hangul` → 한글 or `annyeong` → 안녕. Open the chevron to see every match.
The offline list covers 40 consonants and vowels, all 399 open syllables,
common final consonants and a small everyday vocabulary. Use **English → Hangul**
for `water` → 물 and **Korean → Hanzi** for `mul` → 水. For unrestricted typing,
the Korean two-set layout remains available under Languages.

The update adds the supplement once to active built-in dictionaries. It preserves
personal mappings and leaves replacement dictionaries alone. To restore built-ins
manually, use **We Board → Dictionary**. Run `python3 scripts/build-hangul.py --check`
to verify the shared Hangul asset without the book sources.

English → Cuneiform and **A Taste of Cun readings** start enabled. Use **Other cuneiform readings** to enable additional romanized shortcuts, including `ren` → 𒈗. Existing suggestion settings are preserved when the app updates.

Proto-Sinaitic has no dedicated Unicode characters. The keyboard previews the early letterforms from *The Alphabet* and inserts the phone dictionary’s Egyptian mnemonic signs as Unicode text. Hold a candidate to see the text it inserts.

## Dictionary file

In **Dictionary**, choose **Export** to save an editable UTF-8 text file. To import, choose the file and use **Merge** to add new pairs or **Replace** to use the file as your dictionary.

```text
# weboard dictionary
water	水
water	𒀀	# Sumerian
horizontal one	𒀸
thanks	Thank you!
```

Use a tab between each keyword and its output. Repeat the keyword for additional candidates. A `#` after whitespace starts a note. Write `\#` for a literal hash and `\\` for a literal backslash. Legacy Glyphboard files also import, with their first space or tab separating a one-word keyword from its output.

The v2 header also supports language pairs. For example, `ren<TAB>人<TAB>#@pinyin>hanzi person` makes the mapping available through Mandarin Pinyin → Hanzi. A comma joins multiple pairs. Files with ordinary `#` notes and no language tags still import.

The bundled dictionary covers the local Heisig tables with Japanese Rōmaji for 3,030 RTK characters and Mandarin Pinyin for 3,035 RTH and 3,018 RSH characters. It also includes readings for Kangxi radicals and encoded teaching components with attested readings. Cuneiform vocabulary includes the 300 signs from *A Taste of Cun*, their book readings, and additional English sign meanings.

Existing installations with an unedited bundled dictionary receive the new vocabulary automatically. For an edited or replaced dictionary, **Add built-in words** merges it in. **Uninstall built-in words** removes
the bundled entries while keeping personal imports and edits. For older dictionaries
without ownership records, an exact match including notes and languages counts as
a built-in. Export a copy first if you have identical personal entries. [Bundled dictionary](app/src/main/assets/dictionary.txt)

Dictionary storage and candidate ranking are local. The keyboard bundles fonts for cuneiform, Egyptian, and Paleo-Hebrew suggestions. Each receiving app controls how inserted text renders.

## Source and build

Edit the order and labels in `app/src/main/java/org/weboard/ime/data/Layouts.java`
and the physical rows in `KeyRows.java`. The same rows define glide geometry.
Declare the corresponding Android subtype in `app/src/main/res/xml/input_method.xml`.
`Toolbar.java` defines tool order and names. The APK runs independently of Gboard.


- `app/` contains the Android input method, keyboard views, dictionary editor, and file picker.
- `core/` contains the Java parser and candidate index.
- `words/` contains the curated mappings and cross-script readings. `make dictionary` refreshes the bundled file from these lists, the books, and Unicode radical names.

`scripts/build-heisig-readings.py` refreshes `words/heisig.tsv` from a Unihan archive, the three local character CSVs, and an optional component table. `make dictionary` uses the checked-in readings table.

Set `ANDROID_HOME` to an Android SDK with platform 35 and build tools 35.0.0. Use JDK 17.
On NixOS, the APK build uses `shell.nix` to supply these when `ANDROID_HOME` and
`ANDROID_SDK_ROOT` are unset and there is no `local.properties` file.
Device installs use `adb` from `PATH` by default.

```sh
make apk           # build/weboard-debug.apk
make optimized-apk # build/weboard-optimized.apk, optimized with R8, debugging off
make install       # copy the APK into $PREFIX/share/the-we-board
make develop       # link the APK into the prefix for local builds
make uninstall     # remove the APK from the prefix
make install-latest # build the current checkout and install over ADB
make device-install # alias for the same device install
make core-test     # Java tests without the Android SDK
make test          # core and Android integration tests
make lint
```

The prefix defaults to `~/.global`. The APK builds with the bundled dictionary.
To regenerate that dictionary, use the sibling book checkouts or install
**A Taste of Cun** and **The Alphabet** into the same prefix. Alternatively,
set `CUN_SOURCE` to the directory containing the vocabulary JSON and
`ALPHABET_SOURCE` to the directory containing the alphabet chapters.

Both APKs use the local Android debug signing key so an optimized sideload can
update an existing debug install built with that key. Keep that key outside
the checkout. Check the signer with `apksigner verify --print-certs` before
distributing an update.

### Measuring typing

The [English suggestion benchmark](tests/typing-benchmark/README.md) compares spelling, clean and mistyped prefixes, next-word prediction and literal retention across checkouts.

Run `core/benchmark/run 0635352 worktree` with OpenJDK 17 to compare dictionary
lookups against 1.3.1. Both revisions use the same words and learned selections.
The benchmark reports CPU time, wall time, and bytes allocated per lookup.

To measure Android touch handling, select a disposable emulator with
`ANDROID_SERIAL`. In the Android build environment, run the following commands.

```sh
make apk
./gradlew :app:assembleDebugAndroidTest
adb install -r build/weboard-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w org.weboard.ime.test/org.weboard.ime.TouchBenchmark
```

The test finds each letter by its label, taps its center, and checks the
resulting text. It times Android view dispatch with a recording listener.
Compare like builds on the same device. The optimized build can inline the
listener, so use debug builds for this test. Test the optimized APK in a real
editor to check haptics, display response, and overlapping taps.

## Tools from chat

A tool can include a JavaScript function body in a `plugin` block. It gets a copy of its own saved data and the current event. It returns rows for the app to draw. Running code in a short-lived worker keeps it away from the page, Android bridge and account credentials. The app checks the first view before saving. Bad code leaves the old tool in place. Changes to app settings go through the app's own checks.

Choose a tool's location button to request approximate location, or its file button to pick a text file to read or save. Sharing opens the system chooser. Only use tools you trust with the data you give them. Use history to restore older tools. Restoring a tool cannot take back a file sent or saved outside the app. Adding a new Android capability that the app does not yet expose requires a new build.


### Clipboard

Open **Clipboard** on the keyboard toolbar to paste or pin the current clip. Turn on **Clipboard history** to keep recent clips for one hour. Tap a card to paste, or swipe the suggestion strip for individual pieces of copied text such as an address, phone number or URL. Hold a card to pin, unpin, edit text or delete. Use **Select** to change several clips together. Pinned clips stay until removed, including the text pinned in a previous installation.

History holds up to 40 recent clips and 12 images across recent and pinned items. Images up to 32 MiB keep their original bytes. Tap a thumbnail to paste into an editor that accepts that image format. Enable **Save recent screenshots** in Clipboard settings to include new captures from your device's screenshots folder. The keyboard asks for photo access when you enable this option. Turning this off removes unpinned screenshots unless you also copied them yourself.

Settings → Clipboard controls history and the recent-copy suggestion separately. Turning history off clears recent clips and keeps pins. The keyboard skips history in password fields, incognito mode and editors that request no learning, and excludes clips marked sensitive by their source app.

English suggestions use up to two words of context on the device. A mistap early in a word can still suggest its completion. Strong matches can restore a missing space. Backspace immediately after an automatic correction restores the original input. Swear words and regional spellings are included in the ordinary dictionary.

While typing in English, the strip reserves the first two places for words. A recognized word such as **Cake** can offer a nearby-key alternative such as **Came**. Space keeps **Cake**. If the word has an emoji match, tap the emoji to replace just that word. An exact dictionary mapping takes priority over the emoji. Open the arrow for all matches, or turn off **Emoji suggestions** in emoji settings.
