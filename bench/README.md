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

## Live review

Use a dedicated personal key for this single-device experiment. The phone must decrypt it to make a request. A compromised phone could expose it. [OpenAI recommends a backend for apps you distribute](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety).

Install your own personal APK and its matching test APK as above. Set `OPENAI_API_KEY` in the repo’s ignored `.env` file or your shell. With Python 3.10+, OpenSSL and the phone unlocked, run this from the repo root.

```sh
python3 bench/provision.py
adb -d uninstall dev.tapline.test
```

The script checks both installed APKs against your builds. It encrypts the API key on your computer using a public key from Android Keystore. Only the encrypted value is passed to adb. Use Thinkum’s **Review swipes with GPT** switch to enable paid requests across ordinary text fields, or add `--enable` when provisioning. Remove the key in Thinkum to erase the phone’s copy.

For an optional paid end-to-end test, install both bench APKs, select Thinkum and turn on review. This sends synthetic swipe candidates and tests acceptance, undo and a stale reply.

```sh
adb -d shell am instrument -w -e online yes -e class dev.tapline.bench.KeyboardTest#liveReview dev.tapline.bench.test/androidx.test.runner.AndroidJUnitRunner
```

To replay the saved exercise using the phone’s live reviewer, install the matching app test APK, then run the following command. It makes one paid request for each sentence using the current decoder and a fresh vocabulary. It doesn’t change the saved exercise.

```sh
adb -d shell am instrument -w -e online exercise -e class dev.tapline.OnlineReviewTest#replayExercise dev.tapline.test/androidx.test.runner.AndroidJUnitRunner
```

Review uses GPT-6.3 Astra and waits 850 ms after the last input. Requests are at least three seconds apart and use `store: false`. An in-flight request can still incur charges if you resume typing. The model returns only candidate indices. Offline suggestions keep working while it runs.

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
