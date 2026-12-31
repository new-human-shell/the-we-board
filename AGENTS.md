# We Board

Keep haptics on first contact. A letter commits on release or when the next
thumb lands. Preserve cancellation, the configured hold interval, alternates,
spacebar cursor movement, and the same performClick path for accessibility.
Treat private fields as private even during the first frame of a press.

Keep parsing, indexing, and ranking on the dictionary worker. The strip and
the expanded grid share one immutable result. Reserve the first two positions for ordinary word suggestions when available.
Within mappings, exact matches precede completions, usage ranks each group,
and ties follow dictionary order. Preserve every
eligible output in the expanded grid.

Build with make optimized-apk. Run the full core-test, test and lint suite
only on explicit request. Use the README benchmarks to distinguish view dispatch, candidate lookup and device
latency. Check real typing on the optimized APK as well. Keep the installed
package name and signing certificate across updates. Never commit signing keys.

Keep normal language typing as the default. Put the keyword dictionary, script
pairs and candidate settings under Settings → We Board. Enable them on English
(US) with Use We Board suggestions. Preserve personal mappings across updates.

The reference for key and settings geometry is in for-we-board/. The twelve
layout IDs and order in Layouts follow the Gboard 18.8.4 capture. Keep both
IPA layouts distinct. Use KeyRows for the visible letters and glide geometry.
Test the actual packaged word lists on Android. AAPT unwraps .gz assets, so
the compressed word lists use .gzip. Keep the APK independent of Gboard.

For a release, push source changes to master. The hosted Android preview
publisher signs the existing download and verifies both mirrors. To retry
a completed build, choose We Board in the hub's [Update apps](https://github.com/thedynamiclinker/thedynamiclinker.com/actions/workflows/update-apps.yml) action.
Preserve the preview signing record and the app and keyboard profiles.
