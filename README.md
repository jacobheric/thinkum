# Thinkum

*The thumb is a harsh mistress.*

I got tired of fixing every other word I swiped, so I built my own Android keyboard.

Swipe from halfway between `i` and `o` to `f`. After “what” you probably meant *if*. After “a cup” you probably meant *of*.

Thinkum uses the shape of your swipe, [English word frequencies](app/src/main/assets/NOTICE.md) and a small language model called [DistilBERT](app/src/main/assets/MODEL.txt) to make that call. It runs offline and has no internet permission.

## Install

Connect an ARM64 phone running Android 12 or later and enable USB debugging.

On your computer, install JDK 21, Android SDK Platform 36, Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME`. Make sure `adb`, `curl` and `shasum` are on your path.

```sh
./build.sh
adb -d install -r app/build/outputs/apk/personal/app-personal.apk
```

The first build downloads the model and runs the unit tests. You can also [run the swipe tests on your phone](bench/README.md).

Open Thinkum and tap **Enable Thinkum**, then **Choose keyboard**. Use Android’s keyboard switcher to switch back.

In **Practice**, type `a penny saved` and a space. Tap ✦ to finish the saying. Backspace undoes it.

Sometimes two words have the same swipe. If you get “we are seeing” and swipe “up” next, tap **seeing → setting**. Backspace undoes the edit.

Hold the period for `...`. Tap space afterward if you want one.

Hold a top-row letter for its number. A few terms also work in one swipe, like `401k` across `r p q k`. Use **?123** for other numbers.

Hold the spacebar to dictate. The first time, allow microphone access and hold it again. Speak when you see **Listening**. Pause or tap space to finish. **Cancel** discards the whole take.

Thinkum shows suggestions from your Android autofill provider, including Bitwarden, in the same row. [Chrome has its own autofill setting](https://support.google.com/chrome/answer/142893?co=GENIE.Platform%3DAndroid&hl=en).

Tap **Swipe test** next to Practice to check 32 swipes. The test saves only its latest run on the phone, including swipe paths and guesses. Tap **Delete results** to clear it. You can [compare guesses over USB](bench/README.md#compare-a-swipe-test).

## Privacy

Dictation uses Android’s on-device English speech recognition. Thinkum doesn’t save audio or fall back to a cloud service.

**Learn my style** is on by default. Spell a new word of four or more letters once to add it to the swipe dictionary. If Thinkum tries to correct it, tap your spelling. Use a phrase twice and Thinkum can suggest the rest. Unsent drafts count, and suggestions can carry across apps. Practice and private fields are excluded.

Thinkum saves words and word pairs locally. For longer sequences (up to ten words) it stores hashes and counts.

Turn off **Learn my style** to pause learning and hide personal suggestions. **Forget learned words** deletes the counts.

---

The name comes from “That Dinkum Thinkum” in Robert A. Heinlein’s *The Moon Is a Harsh Mistress*.
