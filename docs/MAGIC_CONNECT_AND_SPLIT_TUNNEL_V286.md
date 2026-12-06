# V286 — one button, one decision

The reader's three complaints, in their own words:

> «بهترین سرور را پیدا کن و وصل شو» هنوز یک دکمهٔ واقعی نیست.
>
> جیتر هنوز مدتی طولانی خط تیره است، و وقتی عدد می‌آید معلوم نیست از چه ساخته شده.
>
> «فقط برنامه‌هایی که انتخاب می‌کنم» را زده‌ام و باز همه‌چیز از VPN رد می‌شود.

They were all correct, and the third one was the serious one: that mode had never worked.

---

## ۱. The P0: "only these apps" tunnelled every app

`establishTun` read the split-tunnel settings and asked `VpnService.Builder` for both halves of one
sentence:

```kotlin
// V281 — before V286
policyOk = runCatching { builder.addDisallowedApplication(packageName) } …   // self out
packages.forEach { pkg ->
    runCatching { builder.addAllowedApplication(pkg) }                        // chosen in
        .onFailure { diag.error("TUN", "split-allow-failed", it, …) }
}
```

Android's own contract, from `android.net.VpnService.Builder`:

> A `Builder` may have only a set of allowed applications OR a set of disallowed ones, but not both.
> Calling this method after `addDisallowedApplication` has already been called, or vice versa, will
> throw an `UnsupportedOperationException`.

So every `addAllowedApplication` threw immediately, the throw was caught, logged as
`split-allow-failed`, and discarded. The builder had no allowed list at all, which means every app
on the device captured — the exact opposite of the mode's promise, with a tunnel that worked
perfectly for everything. Nothing on screen could catch it: the VPN was up and
*almost* everything was fine.

**The fix is structural, not a `when`-branch edit.** The decision moved into
`core/SplitTunnelPolicy.kt`, a pure value, and `establishTun` only executes it:

| mode | plan |
|---|---|
| `ALL_APPS` | disallow-only, exactly one entry: this app |
| `ONLY_SELECTED`, non-empty | **allow-only**, the chosen packages; self stays out by absence |
| `ONLY_SELECTED`, empty | disallow-only, every package `PackageManager` reports (an allow-list of zero is not "allow none" in Android) |
| `BYPASS_SELECTED` | disallow-only, self first, then the chosen packages |

Two consequences are deliberate. First, `self` can never appear in an allow-only plan — a plan that
names the app would route its own proxy traffic into its own tunnel. Second, an empty selected list
is still honest: the plan records in the diagnostic stream that the installed list is what bounds
"nothing at all", rather than pretending the bound is complete.

A package that has been uninstalled since it was chosen throws `NameNotFoundException` from
`verifyApp`; that is the ordinary case, it is counted and logged as `split-tunnel-refused`, and it
does not cost the reader the connection.

## ۲. A settings change rebuilds the tunnel

`addAllowedApplication` is fixed for the life of one `Tun`. A toggle that only rewrote settings
would not reach the running tunnel until the reader disconnected and reconnected, and the switch
would look broken in the one place it is read. `updateSettings` already had a predicate for "this
change needs the tunnel rebuilt" (`familyChanged`); split-tunnel membership now joins it, so a
mode change or a package change rebuilds the tunnel the same way a DNS change does.

## ۳. Magic connect

The ask was one button that "finds the best server in every respect and connects". The product had
the two halves and neither was the button: `smart { … }` ranked the library and handed the winner to
a caller (the Servers long-press, and nowhere else), while `runAutoServerSelection(connect = true)`
applied the automatic-connect policy's pick without measuring anything.

`AppRepository.magicConnect(onConnect)` is the join: rank the whole library, connect to the winner
through the same `onConnect` path every other connect uses. The guards are the interesting part and
they are ordered:

1. a sweep is running → "wait for the running measurement to finish";
2. a global task owns the phone → "MarbleNG is busy with another task";
3. this flow is already in flight → "the ranking is already running";
4. the library is empty → "add a server first";
5. `SmartRankGate` → its own cooldown/busy sentence.

The gate is acquired only once there is work to protect, and it is released by `smart`'s `onDone`
hook — which runs from a `finally`, on a rejected `task`, and when no candidate wins. The first
draft released it inside `onBest`, so a ranking that found nothing left both buttons permanently on
"Finding the best route".

`MarbleMagicConnectButton` draws four captions, in this precedence: finding (a run is in flight),
connecting (the winner is being dialled), not now (no server, or a sweep owns the phone), and the
offer. Only the last one accepts a tap. On Home it sits directly under the hero, inside the
always-visible Connect section — *not* in Quick Actions, which the layout sheet can hide: a connect
verb that disappears with a preference is the hidden verb this release is about. On Servers it sits
directly under "Test all". Both are full width, because the subtitle is a sentence. The Servers
long-hold still opens the same flow through the same method.

## ۴. The jitter the reader never saw

V285 made the statistic honest but left the supply untouched, so the tiles still printed a dash for
minutes:

- **The cold head.** The first sample after the multi-second cadence gap pays a fresh handshake.
  It was included in the delta chain, so the *gap* was published as jitter. It is now marked cold
  and breaks the chain; the warm samples behind it pair with each other.
- **Three samples, one or two deltas.** A three-sample burst carries a cold head and two warm
  readings, so it contributes one delta inside itself (two if the next burst's own head were
  admissible, which it is not). The window held twelve slots — three bursts, six deltas at most,
  against a floor of eight — so the live jitter could not publish *at all*, which is the reader's
  "jitter never appears". A burst is four samples now (two or three deltas) and the window is
  twenty slots, which holds five full bursts: four of them reach the floor with room for a failed
  sample. A `HighJitterShield` plan still owns its own burst size, because that plan trades burst
  length for cadence under a 30-probes-per-minute budget.
- **The cadence needed no change.** A first draft also forced the *degraded* interval until the
  chain warmed, on the belief that an unpublished jitter read as "calm" to `AdaptiveProbeCadence`.
  The opposite is true: its calm test is `jitterMs in 0..12`, so `UNKNOWN_MS` (−1) resets the streak
  and the probe already runs at the normal interval until a real number exists. That draft would
  have *slowed* the first cycle rather than speeding it up, and a link whose jitter really is too
  large to publish would have bought itself a probe every 8 s forever. It was reverted, and the
  reasoning is written down where the cadence is read so it cannot be "fixed" again.
- **The count travels with the number.** `BenchmarkResult.jitterDeltas` carries the number of
  adjacent deltas the value was computed from (`-1` for a row written before the field existed), and
  the Home hero's gate reads it. Counting samples and comparing with a delta floor was one sample
  short by construction, which is how one benchmark was accepted on the Servers row and rejected on
  Home.
- **The batch floor is a chain.** `PingBudget.jitterSamples` is `BENCHMARK_MIN_DELTAS + 2` (5) at
  the bottom and 8 at the top, so even the smallest batch carries a publishable chain.

## ۵. The dictionary caught up

The split-tunnel review dialog branched on a local `persian` flag and carried hardcoded Persian —
the one surface in the product that spoke a language the dictionary could not see, search or test.
Every string on it is a `trx()` key now, including the sentence that says the review is local, that
the list is replaced, and that the tunnel is rebuilt on the spot. The magic-connect copy (four
captions, five refusals, and the one sentence that carries a live server name) is in the lexicon and
in `FaRuntimePatterns`; the name is isolated with FSI/PDI rather than transliterated.

## ۶. Tests

| file | pins |
|---|---|
| `core/SplitTunnelV286Test` | every mode produces exactly one kind of list; self never appears in an allow-list; empty-selected really captures nothing; the field accepts every separator |
| `core/JitterWindowV286Test` | the cold head breaks the chain; eight warm deltas are a live verdict and seven are not; `jitterDeltas` survives the JSON round trip as `-1` for legacy rows; a five-sample batch always carries the bench chain |
| `model/MagicConnectV286Test` | the four captions and their precedence; "offered" and "tappable" are the same predicate |
| `model/PingBudgetTest` | the new jitter floor of 5 and ceiling of 8 |
| `ui/MagicConnectPersianV286Test` | every new label and refusal is Persian; the winner sentence isolates the name; the pattern is anchored |
| `ui/SplitTunnelAndMagicConnectV286Test` | the dialog speaks through the dictionary; the four scaffolds survive; both pages draw the one button and call the one method; `busy` reads `magicConnectInFlight` |

## ۷. What was deliberately not done

- **No second ranking implementation.** `magicConnect` delegates to `smart`; the hold and both
  buttons are three doors to one flow.
- **No re-connect of a live best route.** If the winner is already connected, the tunnel is left
  alone and the message says so. `startConnection` would debounce it into a no-op anyway, and a
  flash of CONNECTING is worse than a sentence.
- **No `QUERY_ALL_PACKAGES`.** The empty-selected rule names what `PackageManager` will admit to
  under the existing `<queries>` declaration (launcher-intent apps) — which is also the set a
  person can actually open. The diagnostic says so; the product does not claim more.
- **No claim that the split list survives uninstall gracefully.** A missing package is logged and
  skipped, not silently rewritten out of the stored string.
