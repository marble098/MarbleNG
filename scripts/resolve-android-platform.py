#!/usr/bin/env python3
"""Resolve the stable SDK platform package for an Android compileSdk API level.

MARBLE_SDK_PLATFORM_MINOR_V282 — a second argument names the *minor* the app has
to compile against (``compileSdkMinor`` in app/build.gradle.kts). It is a minimum,
not an exact match: androidx publishes its own floor (Compose 1.14 and its
siblings refuse `checkDebugAarMetadata` against anything below 37.2) and Google
publishes the platform, so asking for exactly the number androidx named would
break the build the day a ``37.3`` lands and ``37.2`` is retired. A stable minor
below the floor is never selected.
"""

from __future__ import annotations

import re
import sys

PACKAGE_RE = re.compile(r"^\s*(platforms;android-([^\s|]+))\s*\|")


def listed_platforms(text: str) -> set[str]:
    """Return package IDs in sdkmanager --list's Installed/Available tables."""
    return {
        match.group(1)
        for line in text.splitlines()
        if (match := PACKAGE_RE.match(line))
    }


def stable_candidates(
    api: str,
    package_ids: set[str],
    minimum_minor: int | None = None,
) -> list[str]:
    """Highest stable minor at or above the floor; the legacy name only as last resort.

    Without a floor this keeps the historical V270 order (``.0`` first, then the
    highest minor). With one, the highest numbered minor wins — that is what the
    app was asked to compile against — and directories below the floor are not
    candidates at all.
    """
    prefix = f"platforms;android-{api}"
    minor_re = re.compile(rf"^{re.escape(prefix)}\.(\d+)$")
    minors: list[tuple[int, str]] = []
    for package_id in package_ids:
        match = minor_re.fullmatch(package_id)
        if match:
            minors.append((int(match.group(1)), package_id))

    if minimum_minor is not None:
        eligible = [
            package_id
            for minor, package_id in sorted(minors, reverse=True)
            if minor >= minimum_minor
        ]
        # The legacy unversioned package carries no minor, so it cannot satisfy a
        # floor: it stays a last resort only when it is the sole stable name.
        if eligible:
            return eligible
        return [prefix] if prefix in package_ids else []

    candidates: list[str] = []
    zero = f"{prefix}.0"
    if zero in package_ids:
        candidates.append(zero)
    candidates.extend(
        package_id
        for _, package_id in sorted(minors, reverse=True)
        if package_id != zero
    )
    if prefix in package_ids:
        candidates.append(prefix)
    return candidates


def resolve(
    api: str,
    text: str,
    minimum_minor: int | None = None,
) -> tuple[str | None, list[str], list[str]]:
    packages = listed_platforms(text)
    all_platforms = sorted(packages)
    candidates = stable_candidates(api, packages, minimum_minor)
    return (candidates[0] if candidates else None, candidates, all_platforms)


def main() -> int:
    if len(sys.argv) not in (2, 3) or not re.fullmatch(r"\d+", sys.argv[1]):
        print(
            f"Usage: {sys.argv[0]} <compileSdk-api-number> [<minimum-minor>]",
            file=sys.stderr,
        )
        return 2

    api = sys.argv[1]
    minimum_minor: int | None = None
    if len(sys.argv) == 3:
        if not re.fullmatch(r"\d+", sys.argv[2]):
            print(
                f"Usage: {sys.argv[0]} <compileSdk-api-number> [<minimum-minor>]",
                file=sys.stderr,
            )
            return 2
        minimum_minor = int(sys.argv[2])

    selected, candidates, all_platforms = resolve(api, sys.stdin.read(), minimum_minor)
    floor = "" if minimum_minor is None else f" at or above minor {minimum_minor}"
    if selected:
        print(selected)
        print(
            f"Resolved compileSdk {api}{floor} to {selected} "
            f"(stable candidates: {', '.join(candidates)})",
            file=sys.stderr,
        )
        return 0

    print(
        f"No stable Android SDK platform package found for compileSdk {api}{floor}.",
        file=sys.stderr,
    )
    print(
        "Platforms listed by sdkmanager: "
        + (", ".join(all_platforms) if all_platforms else "(none)"),
        file=sys.stderr,
    )
    print(
        "Expected platforms;android-"
        f"{api}.0 or a numeric platforms;android-{api}.<minor> "
        "package (preview, beta and extension packages are ignored).",
        file=sys.stderr,
    )
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
