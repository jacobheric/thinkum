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
