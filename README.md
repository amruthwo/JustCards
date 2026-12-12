# Just Cards

Just Cards is an offline, private, free and open source way to play card games with friends who are in the same
room: living room, dinner table, campfire. It aims to be as simple as real cards, but more convenient, and fun.

- **Android** is the main app and the only device that hosts a game.
- **iPhone, iPad, laptop and desktop** join through their web browser, served by the Android host over local Wi-Fi
  or a hotspot. No install, no internet.
- No accounts, ads, analytics or real money.

## Status

Early development. There is a free-play table (one deck, no rules, our own card designs in three themes) that
other phones and computers join from a browser, from the Android app, or with a 6-digit code at
[amruthwo.github.io/JustCards](https://amruthwo.github.io/JustCards/). It plays Crazy Eights, Go Fish, Blackjack (play money) and Klondike solitaire, with rules guides and beginner hints. A tablet or laptop can be the shared table screen, latecomers wait in line, and hosting can be handed to another phone mid-game. Progress is tracked in [docs/PROGRESS.md](docs/PROGRESS.md), and what we have
learned about phones and browsers is in [docs/platform-findings.md](docs/platform-findings.md).

## Building

Needs a JDK (17 or newer) and the Android SDK. Node.js is downloaded by the build.

```
./gradlew :core:allTests          # engine tests
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/
```

Release builds are signed with the project key when `keystore.properties` is present, and with the shared debug
key otherwise.

## How this was made

Just Cards is written with the help of Claude Code, Anthropic's AI coding tool. A person decides what to build,
reviews the work, and tests every phase on real phones, tablets and computers. Bugs and rough edges are ours to
fix: please report them in the issues.

## License

Code: GNU General Public License, version 3 or (at your option) any later version (GPL-3.0-or-later). See
[LICENSE](LICENSE). Artwork and other assets are listed with their sources and licenses in [ASSETS.md](ASSETS.md).
