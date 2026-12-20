# Third-party notices

Keyo itself is MIT-licensed (see `LICENSE`). The build downloads the
following third-party libraries into `libs/`; they are not committed to
this repository. All are licensed under the Apache License 2.0
(https://www.apache.org/licenses/LICENSE-2.0).

| Library | Version | Source |
| --- | --- | --- |
| ZXing core | 3.5.3 | Maven Central `com.google.zxing:core` |
| Okio | 1.17.4 | Maven Central `com.squareup.okio:okio` |
| Lottie | 4.2.2 | Maven Central `com.airbnb.android:lottie` |
| AndroidX DynamicAnimation | 1.0.0 | Google Maven `androidx.dynamicanimation:dynamicanimation` |
| AndroidX Collection | 1.1.0 | Google Maven `androidx.collection:collection` |
| AndroidX Core | 1.13.1 | Google Maven `androidx.core:core` |

Notes on modifications made at build time by `build.sh`:

- Lottie: `LottieAnimationView` classes are dropped (they require
  AppCompat); Keyo only uses `LottieDrawable` on a plain `ImageView`.
- AndroidX Core: only five classes actually referenced by Lottie and
  DynamicAnimation are kept (`TraceCompat`, `ObjectsCompat`, `Pair`,
  `PathInterpolatorApi14`, `PathInterpolatorCompat`).

`assets/passkey_privileged_apps.json` is the privileged-apps allowlist
published by Google for passkey providers
(https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json),
with one additional entry for the berries browser.
