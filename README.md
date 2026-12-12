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

Type `can we meat at the park` and pause. Tap **meat → meet** to change the word, or keep typing to ignore it.

Hold the spacebar to dictate. The first time, allow microphone access and hold it again. Speak when you see **Listening**. Pause or tap space to finish. **Cancel** discards the whole take.

Thinkum shows suggestions from your Android autofill provider, including Bitwarden, in the same row. [Chrome has its own autofill setting](https://support.google.com/chrome/answer/142893?co=GENIE.Platform%3DAndroid&hl=en).

## Privacy

Dictation uses Android’s on-device English speech recognition. Thinkum doesn’t save audio or fall back to a cloud service.

**Learn my style** is on by default. After you use a phrase twice, Thinkum can suggest the rest when you type the first few words. Unsent drafts count, and suggestions can carry across apps. Practice and private fields are excluded.

Thinkum saves words and word pairs locally. For longer sequences (up to ten words) it stores hashes and counts.

Turn off **Learn my style** to pause learning and hide personal suggestions. **Forget learned words** deletes the counts.

---

The name comes from “That Dinkum Thinkum” in Robert A. Heinlein’s *The Moon Is a Harsh Mistress*.
