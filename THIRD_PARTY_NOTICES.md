# Third-party notices

## Noto fonts

`NotoSansCuneiform-Regular.ttf`, `NotoSansEgyptianHieroglyphs-Regular.otf`, and
`NotoSansPhoenician-Regular.otf` are bundled unchanged under the SIL Open Font
License 1.1. The notices and license are in `licenses/Noto-OFL.txt`.

## Proto-Sinaitic previews

The preview atlas renders the 22 early letters from the book *The Alphabet*,
using Yoram Gnat’s Proto-Canaanite outlines as credited in the book. The images
are previews. The inserted text uses the Egyptian mnemonic forms supplied in
the phone dictionary. [Typeface and documentation](https://culmus.sourceforge.io/ancient/index.html)

## Gradle Wrapper

`gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.jar` are generated
by Gradle 8.11.1. Gradle is copyright its contributors and licensed under the
Apache License 2.0. The license is included in `licenses/Gradle-Apache-2.0.txt`.
The Gradle distribution is downloaded separately and verified against the
SHA-256 in `gradle-wrapper.properties`.

## Build and test dependencies

Android Gradle Plugin, JUnit, and Robolectric are build/test dependencies and
are fetched by Gradle. They are not bundled as application runtime code.
The Android SDK is not included in this source archive.

## Vocabulary

The bundled word list draws on the supplied phone dictionaries, the local editions
of *Remembering Sumerian* and *The Alphabet*, and Unicode’s standardized Kangxi radical names.

`words/heisig.tsv` derives Mandarin and Japanese readings from Unicode 17.0.0
Unihan data. The Unicode data license ships inside the APK.
[Unicode License V3](app/src/main/assets/licenses/Unicode-License-V3.txt)
[Unihan 17.0.0 data](https://www.unicode.org/Public/17.0.0/ucd/Unihan.zip)
· [Unicode Han Database documentation](https://www.unicode.org/reports/tr38/tr38-39.html)

`words/cuneiform-english.tsv` includes English keywords for sign values from
the local book and values checked against ePSD2, the Oracc Sign List, and
the Digital Corpus of Cuneiform Lexical Texts. Source links are in the file.
[Oracc reuse and attribution](https://oracc.museum.upenn.edu/doc/help/visitingoracc/reusingoracc/index.html)

On-device dictation uses the MIT-licensed whisper.cpp 1.8.2 and OpenAI's multilingual Whisper tiny model, quantized to Q5_1. Both licenses are included in the APK under assets/licenses. The build pins and checks the source archive and model.
