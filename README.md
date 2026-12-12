# Thinkum

*The thumb is a harsh mistress.*

Thinkum is an experimental English keyboard for Android. It uses the shape of your swipe, the words you’ve already typed and a small language model to guess what you meant. Everything runs on the phone. No account, API key or internet permission.

The name is a nod to “That Dinkum Thinkum” in Robert A. Heinlein’s *The Moon Is a Harsh Mistress*.

## Try it

[Build and install](#build) on an ARM64 phone running Android 12 or newer. Thinkum follows the system theme.

- Open Thinkum, enable it if needed, then choose it. Tap the globe or hold space to get back to Gboard. The app also has a Switch keyboard button.
- Type `teh` and space. Backspace immediately restores the spelling. Space again keeps it. A green first suggestion marks a pending correction or a swipe result.
- Trace a word from its first letter to its last. Tap a different word in the strip if the first guess is wrong.
- Type `i'll be there in ` and pause after the space. Tap the green suggestion above the keyboard to finish the phrase.
- Type `can we meat at the park` and tap **Fix**. Tap the preview to apply it, keep typing to dismiss it or press backspace immediately after accepting to undo.
- Hold a letter in the top row for its number. Hold comma for an apostrophe or period for a question mark. Shift cycles through uppercase, caps lock and lowercase.
- **Learn my style** starts on and favors recurring words and pairs. Turning it off hides the learned rankings and pauses updates. **Forget learned words** clears them.
- The taller portrait keys are on by default. Switch **Taller keys** off for the original height. **Use context for swipes** and **Suggest phrases** can be switched off independently.
- To try a mix of swiping and tapping, swipe “this” and “is”, tap “a”, then swipe “test”, “of”, “the” and “emergency”. The next swipe inserts the space after “a”.

## What stays on the phone

The APK requests no network permission and has no backend or API key. It reads the active editable field through Android’s InputConnection. It does not import conversation history, access contacts, or send messages on its own. A keyboard can see sensitive input, and apps do not always label fields correctly.

The keyboard reads up to 240 characters before the cursor and one after for suggestions. It skips predictions and context reads for Android password, email address, URL, numeric and no-suggestions fields. When an app requests no personalized learning, personal vocabulary and automatic phrase suggestions are off. Manual Fix, dictionary suggestions and transient on-device swipe scoring can still work in text fields. Swipe paths are used in memory and never saved.

Learning stores up to 1,500 lowercase word and pair counts in private app preferences, without timestamps or chat identifiers. Pairs can contain personal information and influence suggestions across apps. Drafts can contribute even if never sent. Practice is excluded from learning. Backup and device transfer of preferences are disabled.

## How it works

Tap correction scores transpositions, omissions, repeats and nearby keys against English frequencies. Swipes smooth small movements, then use dynamic time warping to compare the ordered turns against QWERTY word shapes. A short drift back to the original key is treated as a tap. Both paths use the same personal word and pair counts.

An 8-bit DistilBERT model runs locally in ONNX Runtime. At a word boundary it scores possible next words both mid-sentence and at the end of a sentence. The next swipe uses these scores if they are ready and the cursor still matches. Otherwise the keyboard uses the gesture and frequency scores immediately. After a pause it also suggests a completion using common text phrases and personal counts. Fix masks words in a short line and proposes a single, close spelling alternative with a strong contextual score. Results are checked against the current field before display and again before acceptance. The input thread never waits for the neural model.

Limitations include English only, a small set of phrase endings and emoji, and occasional wrong guesses on similar swipe paths. Fix checks up to 24 recent tokens in a line of 4–200 characters at the end of the field. It skips links, long numbers and some other sensitive-looking strings. It can be wrong or miss an edit. There is no claim of lower error rates than Gboard without a personal comparison.

## Checking swipe quality

The host and Pixel tests replay the same seeded traces with shifted letter targets, rounded turns and jitter. The Pixel test supplies the correct preceding text and waits for the model. Single-letter taps are excluded. These trials measure how the decoder ranks individual words, so they cannot predict the error rate of a whole message. The separate practice app tests real touch handling, including an offset swipe for each word of the example, the single-letter tap, and a drifting tap.

## Build

Use JDK 21, Android SDK platform 36, build tools 35.0.0 and platform tools. Set `JAVA_HOME` and `ANDROID_HOME` and put `adb` on your path. Run the script in a POSIX shell with `curl` and `shasum` before opening the project in Android Studio. The first build downloads the pinned model and vocabulary into `.tools/models` and verifies both SHA-256 hashes. The APK includes both files.

```sh
./build.sh
adb -d install -r app/build/outputs/apk/personal/app-personal.apk
```

The personal variant is non-debuggable and signed with your local Android development key. Keep that key for upgrades. The Android package and input method identifiers retain the original `dev.tapline` name so existing installations keep their settings and learned words.

## Test

`./build.sh` runs the host tests. The following checks exercise the model and the IME on a connected, unlocked test phone. Enable Thinkum and select it from the keyboard picker before the bench test. The bench uses only its own empty field. The picker assertion targets Android 17.

```sh
./build.sh :app:assembleDebugAndroidTest :bench:assembleDebug :bench:assembleDebugAndroidTest
adb -d install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -d shell am instrument -w dev.tapline.test/androidx.test.runner.AndroidJUnitRunner
adb -d install -r -t bench/build/outputs/apk/debug/bench-debug.apk
adb -d install -r -t bench/build/outputs/apk/androidTest/debug/bench-debug-androidTest.apk
adb -d shell am instrument -w dev.tapline.bench.test/androidx.test.runner.AndroidJUnitRunner
```

## Credits

The [word frequency data](https://pypi.org/project/wordfreq/3.1.1/) and [DistilBERT export](https://huggingface.co/Xenova/distilbert-base-uncased) are credited under `app/src/main/assets`. Android automatically unpacks the gzip word list during packaging.
