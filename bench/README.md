# Testing Thinkum

Run `./build.sh` from the repo root to run the unit tests and build the keyboard. The first build downloads and verifies the DistilBERT model and vocabulary. The APK includes both.

For the phone tests, [install Thinkum](../README.md#install), select it as your keyboard and leave the phone unlocked. Run these commands from the repo root. The package name is still `dev.tapline` so upgrades keep your settings and learned words. Use the same signing key for upgrades.

```sh
./build.sh :app:assembleDebugAndroidTest :bench:assembleDebug :bench:assembleDebugAndroidTest
adb -d install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -d shell am instrument -w dev.tapline.test/androidx.test.runner.AndroidJUnitRunner
adb -d install -r -t bench/build/outputs/apk/debug/bench-debug.apk
adb -d install -r -t bench/build/outputs/apk/androidTest/debug/bench-debug-androidTest.apk
adb -d shell am instrument -w dev.tapline.bench.test/androidx.test.runner.AndroidJUnitRunner
```

The unit tests and the phone tests replay the same swipes with jitter, rounded turns and off-center touches. The phone test gives the model the correct preceding text and waits for its prediction. The scores measure individual words, so they won’t tell you how often you’ll need to fix a whole message.

The bench app sends taps and swipes to its own text field. It checks autocorrect, undo, mixed tapping and swiping, and password input. Dictation tests simulate speech callbacks without using the microphone.

## Compare a swipe test

In Thinkum, tap **Swipe test** next to Practice. Swipe each highlighted word once. The app scores all 32 swipes offline after you finish. It runs the same decoder with a fresh vocabulary and waits for its model at each word. Each wrong guess carries forward until the end of that sentence.

Connect the Pixel over USB and run this from the repo root with Python 3.10 or later.

```sh
python3 bench/compare.py
```

Add `--api` to run a paid [OpenAI Responses API](https://developers.openai.com/api/docs/guides/structured-outputs) comparison. Set `OPENAI_API_KEY` in the shell or in the repo’s ignored `.env` file. The phone needs no key or internet access.

- **Same prior words** gives GPT the keyboard’s previous guesses and up to twelve candidates for the current word. It makes eight calls, one per position across the four independent sentences.
- **Full sentences** gives GPT all the candidate lists in one call. This estimates how well a correction after a pause might work. Use `--api --pause-only` to run just this part.

Both runs send only candidate words, relative scores and the relevant guesses. The answer key and touch coordinates stay local. Neither can choose a word that missed the list. The script also measures median start and end offsets locally in key widths and row heights. Compare words fixed with words lost. Times are for batches, so they don’t predict live keyboard latency.

Thinkum keeps one completed exercise in its app-specific files on the phone. **Delete results** clears it. The USB script reads it into memory. For a repeatable dry run, the Android instrumentation tests create a separate simulated exercise. Use `--demo` to select it. Run the script tests with `python3 -m unittest discover -s bench`.
