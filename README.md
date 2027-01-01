# Pekey

An offline keyboard for Android, made first for Czech and English.
Pekey stands for "Peki's Keyboard".

**No internet, no accounts, no tracking.** The app has no network permission at all
(it is removed in the manifest), so nothing you type can leave your phone.

Download the latest APK from [Releases](../../releases). Android 8.0 or later, 64-bit ARM phones.

## Features

**Typing**
- Czech and English, either one at a time or both together with no switching.
- QWERTZ layout with a Czech top row (ě š č ř ž …). English can use QWERTY.
- Long press for accents and symbols. The hints are shown in the key corners.
- Word suggestions and automatic correction on Space, in three strengths.
- Next-word prediction. For Czech, a small language model reads the whole sentence,
  not just the last word (it can be switched off).
- Pekey learns the words you use, and the pairs and triples of words you write often.
  Nothing is learned in password fields or incognito tabs.
- Emoji in suggestions, emoji with search, and recently used emoji.

**Glide typing**
- Pekey's own glide engine, with no Google library. It is tuned for fast swipes that cut corners.
- A preview of the word while you swipe.

**Tools**
- Voice typing on the phone with [whisper.cpp](https://github.com/ggml-org/whisper.cpp).
  You add the Whisper model file yourself (`ggml-small-q5_1.bin` for best accuracy,
  `ggml-base-q5_1.bin` for slower phones).
- A clipboard history with pins. You choose how long items are kept, and nothing is saved in incognito.
- Text shortcuts, for example with `%date%`.
- Swipe on Space to move the cursor, swipe from Delete to erase words.
- A text editing panel.
- Physical keyboard support, and layouts for email and web address fields.

**Look and settings**
- Key height, keyboard width, a one-handed mode, colours and transparency.
- The settings follow your phone's language: English and most European languages.

**Languages and data**
- Czech and English dictionaries are built in. You can add other languages with an AOSP
  dictionary (`.dict` or `.bin`, for example `main_de.dict`).
- You can add your personal dictionary from Gboard (`PersonalDictionary.zip` or `dictionary.txt`).
- Backup: export your learned words, shortcuts, pinned clipboard items and recent emoji to a file,
  then import it on a new phone.

After installing, turn Pekey on in Android settings (System → Keyboard → On-screen keyboard).

## For developers

### Build

You need JDK 17, the Android SDK (compileSdk 36), the Android NDK and CMake.

```
git clone https://github.com/PekiSpace/Pekey
cd Pekey
# optional, for voice typing:
git clone https://github.com/ggml-org/whisper.cpp app/src/main/cpp/whisper.cpp
./gradlew assembleDebug
```

Without the `whisper.cpp` folder the app builds without voice typing.
The GitHub workflow `build.yml` builds the signed release APK and publishes it to Releases.
A commit whose message contains `[test]` also runs the typing tests in an emulator (`test.yml`).
Their results are in the "testy" release.

### Project layout

| Folder | What is in it |
| --- | --- |
| `app/src/main/kotlin/cz/pekey` | The app in Kotlin: the keyboard service, glide engine, sentence model, settings |
| `app/src/main/cpp` | Native code: the AOSP LatinIME dictionary engine, and the bridge to whisper.cpp |
| `app/src/main/assets` | Dictionaries, the sentence model and translations of the settings |
| `tools/slovnik` | Scripts that build the Czech dictionary and measure predictions |
| `tools/lm` | Training, export and tests for the sentence model |
| `tools/gesta` | Glide typing simulations, and `stojan`, a test rig that runs the real glide code on the JVM |

### Measurements

Measured on text that was not used for building (see the scripts for details):

- **Next word among 3 suggestions:** dictionary alone 13.5 %, sentence model 16.1 %, model and dictionary together 17.0 %.
- **Glide typing** (`tools/gesta/stojan`, simulated fast swipes): 84 % of words from ordinary text are right.

These are simulations. Real fingers and real chat messages differ.

## Licence

Pekey is free software under the [GPL-3.0](LICENSE).

The Czech word pairs in the dictionary and the sentence model were made from
[Universal Dependencies](https://universaldependencies.org) corpora. Two of them
(UD_Czech-PDT and UD_Czech-FicTree) are licensed CC BY-NC-SA, so **Pekey must not be used
commercially**. All sources and licences are listed in [NOTICE.md](NOTICE.md).
