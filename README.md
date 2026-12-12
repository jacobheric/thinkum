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

Open Thinkum and tap **Enable Thinkum**, then **Choose keyboard**. Tap the globe to switch back.

In **Practice**, type `can we meat at the park` and tap **Fix**. Tap the suggestion to change *meat* to *meet*. Backspace undoes it.

## Privacy

**Learn my style** is on by default. Thinkum keeps local counts of words and word pairs, even in unsent drafts. Words you type in one app can show up as suggestions in another. Thinkum skips Practice and fields marked as passwords or private.

Turn off **Learn my style** to pause learning and hide personal suggestions. **Forget learned words** deletes the counts.

---

The name comes from “That Dinkum Thinkum” in Robert A. Heinlein’s *The Moon Is a Harsh Mistress*.
