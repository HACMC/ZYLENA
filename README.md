# ZYLENA Screen Reader

A free Android app that reads the screen aloud in Tagalog or English, made for Sabbath School and EGW Writings.

**Download:** [latest APK](https://github.com/HACMC/ZYLENA/releases/tag/screen-reader-latest)

- Tap the gold floating button to read; tap again to stop. Hold it for more: Back, Pause, Skip, Picture text, Save audio, speed.
- Whole-page reading: it goes through the page from the top, keeps the paragraph being read on screen with a gold outline, and turns to the next day.
- Reads words inside pictures too, without file names, times or sizes.
- Works offline and uses your phone's own voices. Translate uses Google Translate online when there is internet (the text is sent to Google), the free MyMemory translator when Google does not answer (the text is sent to api.mymemory.translated.net), and the on-device translator without internet. With your own free Gemini key (optional), an AI translates by meaning instead; the text is then sent to Google's Gemini API, and on the free plan Google may use it to improve its products. The Bible texts are public domain.

## Install

1. Download the APK from the link above and open it. Allow installing from your browser if Android asks.
2. Open ZYLENA and tap **Turn on in Accessibility**. The app shows each step.

## Building

`ScreenReader/` is the app. `.github/workflows/screenreader.yml` builds it, reads a practice lesson on a
virtual phone (`ScreenReader/testing/`), and publishes the APK when every check passes. Put
`[no phone test]` in a commit message to skip the virtual phone for small changes.

Release APKs are signed with a key kept in the `ZYLENA_KEYSTORE_B64` secret, never in this repository.

## Credits

`ScreenReader/app/src/main/assets/words/tl_stress.dat` (which syllable of a Tagalog word is stressed) is taken from
[Wiktionary](https://en.wiktionary.org), through [kaikki.org](https://kaikki.org/dictionary/Tagalog/), and is under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

The Tagalog AI voice (a trial, off by default, downloaded once from its own page and not part of this repository) is
[Filipino Voice, Piper TTS](https://huggingface.co/IhorShevchuk/piper-voice-tl-filipino) by Ihor Shevchuk, trained on
[filipino-tts-10k](https://huggingface.co/datasets/Ridhesh34/filipino-tts-10k) by Ridhesh Bhati, under
[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/): not for commercial use.

## License and brand

The code is MIT licensed (`LICENSE`); the word list above keeps its own license. The **ZYLENA name, logo, app icon and gold theme are not**:
they belong to ZYLENA and may not be used for other apps without permission. See [TRADEMARKS.md](TRADEMARKS.md).
