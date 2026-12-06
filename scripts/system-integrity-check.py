#!/usr/bin/env python3
# MarbleNG source-wide architecture/integration preflight.
# Compatible with MARBLE_RELEASE_PUBLISH_RESILIENT_V182.
#
# Gradle/Kotlin/native compilers remain the syntax/type/link authority. This checker catches
# structural drift between subsystems before expensive native compilation starts.

from pathlib import Path
import importlib.util
import json
import re

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    file = ROOT / path
    if not file.is_file():
        raise AssertionError(f"missing required file: {path}")
    raw = file.read_bytes()
    if b"\x00" in raw:
        raise AssertionError(f"NUL byte in source: {path}")
    return raw.decode("utf-8")

def workflow(name: str) -> str:
    """The live workflow, and only the live workflow.

    MARBLE_TOOLCHAIN_AUTOPILOT_V211 — this function used to prefer a copy under
    `docs/workflows-pending/`, on the belief that the branch token could not write
    `.github/workflows/*`. It can: the V211 work pushed workflow changes to this branch and watched
    them run. The staged copies were meanwhile **stale against the live files** while every
    invariant read them in preference to the real thing, which is the one failure mode the
    convention could not survive. The directory is gone and the checks below assert that.
    """
    return read(f".github/workflows/{name}")

def _code_mentions(text: str, needle: str) -> bool:
    """`needle` occurs in a shell/YAML line that is not a comment."""
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if needle in line:
            return True
    return False


files = {
    "buildWorkflow": read(".github/workflows/build.yml"),
    # MARBLE_ANDROID_PLATFORM_DIRECTORY_V271 — the one SDK installer every job runs.
    "androidSdk": read("scripts/install-android-sdk.sh"),
    "main": read("app/src/main/java/com/marbleng/app/MainActivity.kt"),
    "permissions": read("app/src/main/java/com/marbleng/app/ui/MarblePermissionOnboarding.kt"),
    "app": read("app/src/main/java/com/marbleng/app/MarbleApplication.kt"),
    "repo": read("app/src/main/java/com/marbleng/app/AppRepository.kt"),
    "store": read("app/src/main/java/com/marbleng/app/data/AppStore.kt"),
    "models": read("app/src/main/java/com/marbleng/app/model/Models.kt"),
    "vpn": read("app/src/main/java/com/marbleng/app/vpn/MarbleVpnService.kt"),
    "xray": read("app/src/main/java/com/marbleng/app/core/XrayManager.kt"),
    # MARBLE_SINGBOX_CORE_V151 — the second engine: the switch, the config writer and the
    # process owner. They are required files now: a build that drops one of them silently
    # turns Settings → Tunnel core into a page that cannot start anything.
    "coreEngine": read("app/src/main/java/com/marbleng/app/core/CoreEngine.kt"),
    "coreUrlTest": read("app/src/main/java/com/marbleng/app/core/CoreUrlTest.kt"),
    "cancelGate": read("app/src/main/java/com/marbleng/app/core/ProbeCancelGate.kt"),
    "rankEngine": read("app/src/main/java/com/marbleng/app/core/PattRankEngine.kt"),
    "linkAuthorityTest": read("app/src/test/java/com/marbleng/app/core/SingBoxLinkAuthorityV156Test.kt"),
    "probeTruthTest": read("app/src/test/java/com/marbleng/app/core/ProbeTruthV156Test.kt"),
    # MARBLE_PING_FALSE_FAILED_V159 — the shared target walk of the two core-measured pings and
    # the test that pins its budget contract.
    "probeTargetWalk": read("app/src/main/java/com/marbleng/app/core/ProbeTargetWalk.kt"),
    "probeTransientTest": read(
        "app/src/test/java/com/marbleng/app/core/ProbeTransientTruthV159Test.kt"
    ),
    # MARBLE_PING_SPEED_V160 — the device-sized measurement pool, the remembered-ping disk form
    # and the two unit tests that pin both.
    "coreBudget": read("app/src/main/java/com/marbleng/app/core/MeasurementCoreBudget.kt"),
    "coreBudgetTest": read("app/src/test/java/com/marbleng/app/core/MeasurementCoreBudgetTest.kt"),
    "rememberedPingTest": read("app/src/test/java/com/marbleng/app/model/RememberedPingV160Test.kt"),
    "singBoxBuilder": read("app/src/main/java/com/marbleng/app/core/SingBoxConfigBuilder.kt"),
    "singBoxTransport": read("app/src/main/java/com/marbleng/app/core/SingBoxTransportTranslator.kt"),
    "sinkholeTest": read("app/src/test/java/com/marbleng/app/core/ResolverSinkholeV163Test.kt"),
    "sinkholeDoc": read("docs/RESOLVER_SINKHOLE_V163.md"),
    "pinnedPeerDoc": read("docs/SINGBOX_PINNED_PEER_V163.md"),
    "singBox": read("app/src/main/java/com/marbleng/app/core/SingBoxManager.kt"),
    "singBoxSession": read("app/src/main/java/com/marbleng/app/core/SingBoxProcessSession.kt"),
    # MARBLE_SINGBOX_ANDROID_CLI_CRASH_V157 — the Android core crashed for every profile, and the
    # product reported it as 17 dead servers. These four files are the answer: the runtime
    # contract that classifies a crash, the canary that asks the binary instead of a server, the
    # gate that stops a sweep on the first local fault, and the test that pins all three.
    "androidRuntime": read("app/src/main/java/com/marbleng/app/core/SingBoxAndroidRuntime.kt"),
    "portGuard": read("app/src/main/java/com/marbleng/app/core/CorePortGuard.kt"),
    "portGuardTest": read(
        "app/src/test/java/com/marbleng/app/core/SingBoxPortSovereigntyV158Test.kt"
    ),
    "portSovereigntyDoc": read("docs/SINGBOX_PORT_SOVEREIGNTY_V158.md"),
    "socksClient": read("app/src/main/java/com/marbleng/app/core/SocksHttpClient.kt"),
    "coreSelfTest": read("app/src/main/java/com/marbleng/app/core/SingBoxCoreSelfTest.kt"),
    "localFaultGate": read("app/src/main/java/com/marbleng/app/core/ProbeLocalFaultGate.kt"),
    "coreCrashTest": read("app/src/test/java/com/marbleng/app/core/SingBoxCoreCrashV157Test.kt"),
    # MARBLE_SINGBOX_STARTUP_GATE_V162 — the local inbound is the tunnel, the controller is a
    # measurement surface. The reported session died at `core-start-timeout` after 12 s with a
    # core that was still alive, because the readiness condition was "inbound AND controller" and
    # the controller is the last thing this core starts. The gate, its two witnesses and the test
    # that proves both on real child processes.
    "startupGateTest": read(
        "app/src/test/java/com/marbleng/app/core/SingBoxStartupGateV162Test.kt"
    ),
    "startupGateDoc": read("docs/SINGBOX_STARTUP_GATE_V162.md"),
    "nativeCoreTest": read("app/src/test/java/com/marbleng/app/core/SingBoxNativeIntegrationTest.kt"),
    "injector": read("scripts/inject-singbox-android-fix.py"),
    # MARBLE_SINGBOX_GO127_FORCE_CLOSE_V161 — the second sing-box backport: the Go 1.27
    # toolchain (mandated by the pinned Xray's go.mod) made the fork's stale
    # v2rayxhttp linkname an undefined symbol at link time. Its injector, its chapter
    # and the PR-time smoke that should have caught run #247 are pinned together.
    "injectorGo127": read("scripts/inject-singbox-go127-fix.py"),
    "go127Doc": read("docs/SINGBOX_GO127_FORCE_CLOSE_V161.md"),
    "coreUpdater": read("scripts/update-core-lock.sh"),
    # MARBLE_ENGINE_SELF_HEAL_V152 — the config doctor is the automatic repair half of the
    # 8.0.6 BLOCKED-root-cause fix, and its unit test pins the shipped failure verbatim.
    "singBoxDoctor": read("app/src/main/java/com/marbleng/app/core/SingBoxConfigDoctor.kt"),
    "singBoxSelfHealTest": read("app/src/test/java/com/marbleng/app/core/SingBoxSelfHealV152Test.kt"),
    "coreLock": read("core-lock.json"),
    "hardener": read("app/src/main/java/com/marbleng/app/core/XrayConfigHardener.kt"),
    "bench": read("app/src/main/java/com/marbleng/app/core/BenchmarkEngine.kt"),
    "tuner": read("app/src/main/java/com/marbleng/app/core/ConnectionTuner.kt"),
    "bufferPolicy": read("app/src/main/java/com/marbleng/app/core/LatencyBufferPolicy.kt"),
    "bufferPolicyTest": read("app/src/test/java/com/marbleng/app/core/LatencyBufferPolicyTest.kt"),
    "mtuPolicy": read("app/src/main/java/com/marbleng/app/core/AdaptiveMtuPolicy.kt"),
    "networkPolicyTest": read("app/src/test/java/com/marbleng/app/core/NetworkPolicyTest.kt"),
    "singBoxTest": read("app/src/test/java/com/marbleng/app/core/SingBoxCoreV151Test.kt"),
    "probeMethodTest": read("app/src/test/java/com/marbleng/app/model/ProbeMethodV151Test.kt"),
    "optimizer": read("app/src/main/java/com/marbleng/app/core/ContinuousRouteOptimizer.kt"),
    "identity": read("app/src/main/java/com/marbleng/app/core/IdentityGuard.kt"),
    "shield": read("app/src/main/java/com/marbleng/app/core/IranShield.kt"),
    "intel": read("app/src/main/java/com/marbleng/app/core/MarbleIntelligence.kt"),
    "resolverCatalog": read("app/src/main/java/com/marbleng/app/core/DnsResolverCatalog.kt"),
    "manual": read("app/src/main/java/com/marbleng/app/core/ManualConfigBuilder.kt"),
    "parser": read("app/src/main/java/com/marbleng/app/core/ProxyParser.kt"),
    # MARBLE_CORE_CONFIG_SUPERSET_V165 — the "can the selected core load this?" boundary, the lossless
    # repair pass, the alias-aware share-link reader, the refusal-storm guard, and the ONE policy patch
    # this app applies to its own core. They are pinned together deliberately: the app may relax only
    # what the core patch actually relaxes, and both must keep agreeing with the pinned source.
    "configSuperset": read("app/src/main/java/com/marbleng/app/core/CoreConfigSuperset.kt"),
    "configRepairs": read("app/src/main/java/com/marbleng/app/core/XrayConfigRepairs.kt"),
    "linkParams": read("app/src/main/java/com/marbleng/app/core/ShareLinkParams.kt"),
    "linkNormalizer": read("app/src/main/java/com/marbleng/app/core/ShareLinkNormalizer.kt"),
    "xhttpExtra": read("app/src/main/java/com/marbleng/app/core/XhttpExtra.kt"),
    "linkWireParity": read("app/src/main/java/com/marbleng/app/core/LinkWireParity.kt"),
    "vlessIpv6Test": read("app/src/test/java/com/marbleng/app/core/VlessXhttpRealityIpv6Test.kt"),
    "vlessIpv6Doc": read("docs/VLESS_XHTTP_REALITY_IPV6.md"),
    # MARBLE_REALITY_MLKEM_HANDSHAKE_V194 — the REALITY handshake-shape fault (missing hybrid
    # key share) and its diagnostic half: the policy that names residual rejections, the test
    # that pins the verbatim keys plus the emitted flag, and the Bug Finder that reports them.
    "realityPolicy": read("app/src/main/java/com/marbleng/app/core/RealityHandshakePolicy.kt"),
    "realityMlkemTest": read("app/src/test/java/com/marbleng/app/core/RealityMlkemHandshakeTest.kt"),
    "realityMlkemDoc": read("docs/REALITY_MLKEM_HANDSHAKE_V194.md"),
    "bugFinder": read("app/src/main/java/com/marbleng/app/core/BugFinder.kt"),
    "blockGuard": read("app/src/main/java/com/marbleng/app/core/ConfigBlockGuard.kt"),
    "preflight": read("app/src/main/java/com/marbleng/app/core/ProfilePreflightValidator.kt"),
    "auditor": read("app/src/main/java/com/marbleng/app/core/ProfileSecurityAuditor.kt"),
    "supersetInjector": read("scripts/inject-xray-config-superset.py"),
    "supersetPolicy": read("native/xraypatch/marble_outbound_policy.go"),
    "supersetPolicyTest": read("native/xraypatch/marble_outbound_policy_test.go"),
    "persianLexicon": read("app/src/main/java/com/marbleng/app/ui/MarblePersianLexicon.kt"),
    "textScale": read("app/src/main/java/com/marbleng/app/ui/MarbleTextScale.kt"),
    "settingsTreeDoc": read("docs/SETTINGS_TREE_TEXT_SCALE_V215.md"),
    "settingsTreeTest": read("app/src/test/java/com/marbleng/app/model/TextScaleV215Test.kt"),
    "marbleApp": read("app/src/main/java/com/marbleng/app/ui/MarbleApp.kt"),
    "supersetDoc": read("docs/CORE_CONFIG_SUPERSET_V165.md"),
    "interopDoc": read("docs/core-interoperability.md"),
    "supersetTest": read("app/src/test/java/com/marbleng/app/core/CoreConfigSupersetV165Test.kt"),
    "repairsTest": read("app/src/test/java/com/marbleng/app/core/XrayConfigRepairsV165Test.kt"),
    "xrayStartFailure": read("app/src/main/java/com/marbleng/app/core/XrayStartFailure.kt"),
    "reservedTagTest": read("app/src/test/java/com/marbleng/app/core/ReservedTagCollisionV183Test.kt"),
    "reservedTagDoc": read("docs/RESERVED_TAG_COLLISION_V183.md"),
    "linkParamsTest": read("app/src/test/java/com/marbleng/app/core/ShareLinkParamsV165Test.kt"),
    "blockGuardTest": read("app/src/test/java/com/marbleng/app/core/ConfigBlockGuardV165Test.kt"),
    "tlsPinning": read("app/src/main/java/com/marbleng/app/core/TlsPinningPolicy.kt"),
    "reachability": read("app/src/main/java/com/marbleng/app/core/MultiVectorReachability.kt"),
    "probe": read("app/src/main/java/com/marbleng/app/core/RouteProbe.kt"),
    "pinningTest": read("app/src/test/java/com/marbleng/app/core/TlsPinningPolicyTest.kt"),
    "pingTruthTest": read("app/src/test/java/com/marbleng/app/core/PingMethodTruthV149Test.kt"),
    "ssh": read("app/src/main/java/com/marbleng/app/core/SshTransportManager.kt"),
    "socks": read("app/src/main/java/com/marbleng/app/core/SocksHttpClient.kt"),
    "resolverPolicy": read("app/src/main/java/com/marbleng/app/core/ResolverEvidencePolicy.kt"),
    # MARBLE_IP_FAMILY_SCAN_V196 — the measured address family of a server, the ladder that
    # keeps a forced family from becoming an outage, and the name-vs-resolver classifier that
    # stopped one failing domain from looking like a resolver storm.
    "familyScanner": read("app/src/main/java/com/marbleng/app/core/IpFamilyScanner.kt"),
    # MARBLE_IP_FAMILY_TRUTH_V197 / MARBLE_SERVER_LOCATION_V197 / MARBLE_IME_HYGIENE_V197 /
    # MARBLE_ROUTE_PROBE_MULTI_TARGET_V197 — the four chapters that came out of one logcat:
    # a scan that could call a dual-stack server IPv4-only, a location test that measured a
    # country and then drew no flag, a keyboard that was asked to hide a hundred times, and a
    # probe that only discovered a filtered target after spending a whole cycle on it.
    "endpointResolver": read(
        "app/src/main/java/com/marbleng/app/core/EncryptedEndpointResolver.kt"
    ),
    "locationResolver": read(
        "app/src/main/java/com/marbleng/app/core/ServerLocationResolver.kt"
    ),
    "locationTest": read(
        "app/src/test/java/com/marbleng/app/core/ServerLocationResolverV192Test.kt"
    ),
    "locationV197Test": read(
        "app/src/test/java/com/marbleng/app/core/ServerLocationResolverV197Test.kt"
    ),
    "ime": read("app/src/main/java/com/marbleng/app/ui/MarbleIme.kt"),
    "imeTest": read("app/src/test/java/com/marbleng/app/ui/MarbleImeHiderTest.kt"),
    "v197Doc": read("docs/IPV6_TRUTH_LOCATION_AND_IME_V197.md"),
    "familyLadder": read("app/src/main/java/com/marbleng/app/core/Ipv6FallbackLadder.kt"),
    "domainFault": read("app/src/main/java/com/marbleng/app/core/DnsDomainFaultPolicy.kt"),
    "stormGuard": read("app/src/main/java/com/marbleng/app/core/DnsStormGuard.kt"),
    "familyScannerTest": read("app/src/test/java/com/marbleng/app/core/IpFamilyScannerTest.kt"),
    "familyLadderTest": read("app/src/test/java/com/marbleng/app/core/Ipv6FallbackLadderTest.kt"),
    "domainFaultTest": read("app/src/test/java/com/marbleng/app/core/DnsDomainFaultPolicyTest.kt"),
    "stormGuardTest": read("app/src/test/java/com/marbleng/app/core/DnsStormGuardV196Test.kt"),
    "familyScanDoc": read("docs/IP_FAMILY_SCAN_V196.md"),
    "ipv6Test": read("app/src/test/java/com/marbleng/app/core/Ipv6LeakHardeningTest.kt"),
    "readme": read("README.md"),
    "addressFamily": read("app/src/main/java/com/marbleng/app/core/AddressFamilyPolicy.kt"),
    "deadlinePolicy": read("app/src/main/java/com/marbleng/app/core/LinkDeadlinePolicy.kt"),
    "backoffPolicy": read("app/src/main/java/com/marbleng/app/core/TurboBackoffPolicy.kt"),
    "dpiFetch": read("app/src/main/java/com/marbleng/app/core/DpiAwareFetcher.kt"),
    "dpiPolicy": read("app/src/main/java/com/marbleng/app/core/DpiEvasionPolicy.kt"),
    "udp": read("app/src/main/java/com/marbleng/app/core/SocksUdpProbe.kt"),
    "privacy": read("app/src/main/java/com/marbleng/app/net/PrivacyAuditor.kt"),
    "bug": read("app/src/main/java/com/marbleng/app/core/BugFinder.kt"),
    "diag": read("app/src/main/java/com/marbleng/app/core/RuntimeDiagnostics.kt"),
    # MARBLE_CORE_OPTIONS_V211 — the cores' own options, written once and never rewritten. The
    # learner that used to live in `TransportAdaptation.kt` is gone with the fragment feature it
    # served; this is its replacement, and it is the only writer of the per-core fields.
    "coreOptions": read("app/src/main/java/com/marbleng/app/core/CoreOptions.kt"),
    # MARBLE_SERVER_TILE_LAYOUT_V208 — the compact server grid, its policy and its test.
    # MARBLE_NATIVE_ANDROID_V213 — the offline flag library: every country the product can name,
    # drawn as vector art, and the circle that frames one.
    "countryFlagArt": read("app/src/main/java/com/marbleng/app/ui/CountryFlagArt.kt"),
    # MARBLE_SERVER_TILE_TRUTH_V210 — what a box may claim, and the name slot's one-line rule.
    # MARBLE_FLOATING_ACTIONS_V210 — the per-theme colours of a floating action, and the chrome
    # that scores the ink on top of them.
    # MARBLE_MERIDIAN_V221 — the flat chapter: the surface switch, the accent, the power
    # projection, the Censorship Lab, the warm cache and the pages that expose them.
    "censorshipLab": read("app/src/main/java/com/marbleng/app/core/CensorshipLab.kt"),
    "corePower": read("app/src/main/java/com/marbleng/app/core/CorePower.kt"),
    "fragmentPolicy": read("app/src/main/java/com/marbleng/app/core/FragmentPolicy.kt"),
    "connectWarmup": read("app/src/main/java/com/marbleng/app/core/ConnectWarmup.kt"),
    "flapGuard": read("app/src/main/java/com/marbleng/app/core/ProfileFlapGuard.kt"),
    "stressMonitor": read("app/src/main/java/com/marbleng/app/core/TcpStressMonitor.kt"),
    "meridianDoc": read("docs/MERIDIAN_V221.md"),
    "meridianTest": read("app/src/test/java/com/marbleng/app/core/MeridianV221Test.kt"),
    "censorshipTest": read(
        "app/src/test/java/com/marbleng/app/core/CensorshipLabV221Test.kt"
    ),
    "corePowerTest": read("app/src/test/java/com/marbleng/app/core/CorePowerV221Test.kt"),
    # MARBLE_SETTINGS_SECTIONS_V210 — the Settings tree: its policy and its test.
    # MARBLE_FRAGMENT_PROFILES_V208 — the rewritten Fragment & Mux stack: the wire policy, the
    # profile ladder and the tests that pin both.
    "singBoxWirePolicy": read("app/src/main/java/com/marbleng/app/core/SingBoxTransportPolicy.kt"),
    "coreOptionsTest": read(
        "app/src/test/java/com/marbleng/app/core/CoreOptionsV211Test.kt"
    ),
    "singBoxWireTest": read(
        "app/src/test/java/com/marbleng/app/core/SingBoxTransportPolicyV208Test.kt"
    ),
    "coreOptionsDoc": read("docs/CORE_OPTIONS_V211.md"),
    "serverTileDoc": read("docs/SERVER_TILE_LAYOUT_V208.md"),
    # MARBLE_SERVER_TILE_TRUTH_V210 / MARBLE_HOME_ROUTE_PING_V210 / MARBLE_FLOATING_ACTIONS_V210
    # / MARBLE_SETTINGS_SECTIONS_V210 — the V210 pass: what a server box may claim, which server
    # the Home ping buttons measure, the per-theme colours of a floating action, and the Settings
    # tree.
    "serverTileTruthDoc": read("docs/SERVER_TILE_TRUTH_V210.md"),
    "homeRoutePingDoc": read("docs/HOME_ROUTE_PING_V210.md"),
    "floatingActionsDoc": read("docs/FLOATING_ACTIONS_V210.md"),
    "settingsSectionsDoc": read("docs/SETTINGS_SECTIONS_V210.md"),
    "homeOnePingDoc": read("docs/HOME_ONE_PING_V208.md"),
    "settingsCopyDoc": read("docs/SETTINGS_ONE_LINE_COPY_V208.md"),
    # MARBLE_ROUTE_ATELIER_V207 — the design grammar and the presentation built against it. They are
    # required files now: a build that drops either one turns Home's default presentation into a page
    # that the dispatcher cannot render, so `read()` failing here is the correct loud answer.
    "routeAtelierDoc": read("docs/ROUTE_ATELIER_V207.md"),
    "strings": read("app/src/main/java/com/marbleng/app/ui/MarbleStrings.kt"),
    # MARBLE_PING_SPEED_DIAL_V199 — the Persian face of the dial, checked like every other file.
    "persianLexicon": read("app/src/main/java/com/marbleng/app/ui/MarblePersianLexicon.kt"),
    # MARBLE_DOCK_SLOT_V167 — the fourth tab's model test and the chapter that explains it.
    "dockSlotTest": read("app/src/test/java/com/marbleng/app/model/DockSlotV167Test.kt"),
    "dockSlotDoc": read("docs/DOCK_SLOT_AND_COMPACT_BANNER_V167.md"),
    # MARBLE_SOCKET_FLIGHT_V168 — the single authority for physical-socket tuning on both
    # engines, the pure HEV YAML policy, their joint regression test and the chapter.
    "socketPolicy": read("app/src/main/java/com/marbleng/app/core/CoreSocketPolicy.kt"),
    "hevPolicy": read("app/src/main/java/com/marbleng/app/core/HevTunnelPolicy.kt"),
    "socketFlightTest": read("app/src/test/java/com/marbleng/app/core/SocketFlightV168Test.kt"),
    "socketFlightDoc": read("docs/SOCKET_FLIGHT_V168.md"),
    "marbleApp": read("app/src/main/java/com/marbleng/app/ui/MarbleApp.kt"),
    # MARBLE_EXPRESSIVE_MOTION_V186 — the motion chapter: its library, the shared motion clock it
    # extends, the pure-math test that pins the wave/stagger/depth contracts, and the chapter.
    "expressiveDoc": read("docs/EXPRESSIVE_MOTION_V186.md"),
    # MARBLE_SERVERS_HIERARCHY_V189 — the Servers page's two levels: the pure size table and plan
    # arithmetic, the test that pins both, and the chapter that explains the nesting.
    "serversHierarchyDoc": read("docs/SERVERS_HIERARCHY_V189.md"),
    "tile": read("app/src/main/java/com/marbleng/app/quicktile/MarbleQuickTileService.kt"),
    "manifest": read("app/src/main/AndroidManifest.xml"),
    "security": read("app/src/main/res/xml/network_security_config.xml"),
    "native": read("scripts/prepare-native.sh"),
    # MARBLE_TUN2SOCKS_SHUTDOWN_V223 — the second datapath's teardown: the Go wrapper (which is
    # copied into the pinned tree), the JNI shim that owns the stop, the Kotlin bridge, the policy
    # the service asks, the test that pins it and the chapter that explains it.
    "t2sWrapper": read("native/tun2socks/main.go"),
    "t2sJni": read("app/src/main/jni/tun2socks_jni.c"),
    "t2sBridge": read("app/src/main/java/com/marbleng/app/nativebridge/Tun2SocksTunnel.kt"),
    "shutdownPolicy": read("app/src/main/java/com/marbleng/app/core/TunnelShutdownPolicy.kt"),
    "shutdownTest": read(
        "app/src/test/java/com/marbleng/app/core/Tun2SocksShutdownV223Test.kt"
    ),
    "shutdownDoc": read("docs/TUN2SOCKS_SHUTDOWN_V223.md"),
    # MARBLE_FDSAN_DOUBLE_CLOSE_V224 — the borrowed-descriptor rule: the HEV JNI bridge (the
    # other side of the boundary the Go wrapper already had asserted), the test that pins the
    # Kotlin-visible half and the chapter that explains the Stack.Wait() close V223 missed.
    "hevJni": read("app/src/main/jni/marbleng_jni.c"),
    "fdsanTest": read(
        "app/src/test/java/com/marbleng/app/core/FdsanDoubleCloseV224Test.kt"
    ),
    "fdsanDoc": read("docs/FDSAN_DOUBLE_CLOSE_V224.md"),
    "build": workflow("build.yml"),
    "gradle": read("app/build.gradle.kts"),
    # MARBLE_TOOLCHAIN_AUTOPILOT_V211 — one version file, read by the settings script, the module
    # build, the wrapper and the workflows; one workflow that resolves and writes it.
    "settingsGradle": read("settings.gradle.kts"),
    "resolveToolchain": read("scripts/resolve-toolchain.py"),
    "rootGradle": read("build.gradle.kts"),
    "gradlewScript": read("gradlew"),
    "toolchainPins": read("gradle/toolchain.properties"),
    "updateToolchain": workflow("update-toolchain.yml"),
    "verify": workflow("verify.yml"),
    "updateCores": workflow("update-cores.yml"),
    # MARBLE_HIGH_JITTER_SHIELD_V206 — the second jitter instrument: the robust estimator, the
    # baseline-relative verdict and the cost-bounded measurement plan, plus the test that pins
    # every claim made about them and the chapter that explains the four defects of the first cut.
    "highJitterShield": read(
        "app/src/main/java/com/marbleng/app/core/HighJitterShield.kt"
    ),
    "highJitterShieldTest": read(
        "app/src/test/java/com/marbleng/app/core/HighJitterShieldTest.kt"
    ),
    "highJitterShieldDoc": read("docs/HIGH_JITTER_SHIELD_V206.md"),
    # MARBLE_NOTIFICATION_CHANNELS_ONCE_V206 — the notifier is a production source too: it was
    # rebuilt on every settings write, i.e. on every keystroke of every settings field.
    "notifier": read("app/src/main/java/com/marbleng/app/core/SmartNotifier.kt"),
    # MARBLE_NOTIFICATION_COUNCIL_V231 — the notification app's copy engine, the test that pins
    # it and the chapter that explains the five-expert review behind it.
    "notificationCopy": read(
        "app/src/main/java/com/marbleng/app/core/NotificationCopy.kt"
    ),
    "notificationTest": read(
        "app/src/test/java/com/marbleng/app/core/NotificationCopyV231Test.kt"
    ),
    "notificationDoc": read("docs/NOTIFICATION_COUNCIL_V231.md"),
    # MARBLE_PERSIAN_DOCK_AND_SHADE_COUNCIL_V232 — real Persian fallback, dock positioning,
    # notification shortcuts and the role-based five-person review.
    "persianLexicon": read("app/src/main/java/com/marbleng/app/ui/MarblePersianLexicon.kt"),
    "dockModel": read("app/src/main/java/com/marbleng/app/model/Models.kt"),
    "dockStore": read("app/src/main/java/com/marbleng/app/data/AppStore.kt"),
    "dockSettings": read("app/src/main/java/com/marbleng/app/ui/SettingsAppearancePages.kt"),
    "dockTest": read("app/src/test/java/com/marbleng/app/model/DockRetirementV258Test.kt"),
    "persianTest": read("app/src/test/java/com/marbleng/app/ui/PersianLocalizationV232Test.kt"),
    "dockCouncilDoc": read("docs/PERSIAN_DOCK_AND_SHADE_COUNCIL_V232.md"),
    "receiver": read("app/src/main/java/com/marbleng/app/MarblePackageReplacedReceiver.kt"),
    # MARBLE_PERSIAN_CONNECT_DOCK_COUNCIL_V233 — the complete-coverage gate, three independent
    # connect buttons and the measured dock indicator.
    "v233PermissionDialog": read(
        "app/src/main/java/com/marbleng/app/ui/MarblePermissionOnboarding.kt"
    ),
    "v233QuickTileCopy": read(
        "app/src/main/java/com/marbleng/app/core/QuickTileCopy.kt"
    ),
    "v233DockSpec": read(
        "app/src/main/java/com/marbleng/app/model/DockIndicatorSpec.kt"
    ),
    "v233PersianTest": read(
        "app/src/test/java/com/marbleng/app/ui/PersianCoverageV233Test.kt"
    ),
    "v233QuickTileTest": read(
        "app/src/test/java/com/marbleng/app/core/QuickTileCopyV233Test.kt"
    ),
    "v233DockTest": read(
        "app/src/test/java/com/marbleng/app/model/DockIndicatorSpecV233Test.kt"
    ),
    "v233CouncilDoc": read("docs/PERSIAN_CONNECT_DOCK_COUNCIL_V233.md"),
    # MARBLE_LATEST_VERSION_RULE_V235 / MARBLE_WEIGHT_LADDER_V235 — the one update rule (newest
    # published wins, beta or release) in its pure-Kotlin, shell and fixture forms, the tests that
    # pin it, the weight ladder's test, and the chapter that records both.
    "latestRule": read("app/src/main/java/com/marbleng/app/core/LatestReleaseRule.kt"),
    "latestRuleTest": read(
        "app/src/test/java/com/marbleng/app/core/LatestReleaseRuleV235Test.kt"
    ),
    "weightLadderTest": read(
        "app/src/test/java/com/marbleng/app/ui/MarbleWeightLadderV235Test.kt"
    ),
    "coreRuleTest": read("scripts/test-core-lock-rule.sh"),
    "v235Doc": read("docs/LATEST_VERSION_RULE_AND_WEIGHT_LADDER_V235.md"),
    # MARBLE_NOTIFICATION_SWITCH_V234 / MARBLE_SHADE_ATELIER_V234 / MARBLE_RTL_CONNECT_CONTROL_V234 —
    # the shade's own route switch, the drawn ongoing item, and the mirrored Home connect control.
    "routeCycle": read("app/src/main/java/com/marbleng/app/core/NotificationRouteCycle.kt"),
    "routeCycleTest": read(
        "app/src/test/java/com/marbleng/app/core/NotificationRouteCycleV234Test.kt"
    ),
    "shadeDesign": read("app/src/main/java/com/marbleng/app/core/NotificationShadeDesign.kt"),
    "shadeView": read("app/src/main/java/com/marbleng/app/core/TunnelNotificationView.kt"),
    "shadeTest": read(
        "app/src/test/java/com/marbleng/app/core/NotificationShadeDesignV234Test.kt"
    ),
    "shadeLayout": read("app/src/main/res/layout/notification_tunnel.xml"),
    "shadeLayoutRtl": read("app/src/main/res/layout/notification_tunnel_rtl.xml"),
    "switchIcon": read("app/src/main/res/drawable/ic_notification_switch.xml"),
    "sourceIcon": read("app/src/main/res/drawable/ic_notification_source.xml"),
    "v234Doc": read("docs/NOTIFICATION_SWITCH_AND_SHADE_V234.md"),
    # MARBLE_NOTIFICATION_PICKER_V238 — the named-route picker: the pure half, the shade rows and
    # the service path that makes a picked route live.
    "routePicker": read("app/src/main/java/com/marbleng/app/core/NotificationRoutePicker.kt"),
    "pickerRowLayout": read("app/src/main/res/layout/notification_picker_row.xml"),
    "pickerRowLayoutRtl": read("app/src/main/res/layout/notification_picker_row_rtl.xml"),
    "pickerRowBg": read("app/src/main/res/drawable/notif_picker_row_bg.xml"),
    "pickerRowDot": read("app/src/main/res/drawable/notif_picker_dot.xml"),
    # MARBLE_SMART_JITTER_V238 — the Smart Jitter Reducer: the pure policies, the controller, the
    # marked sample windows, the probe cadence, the MTU ceiling, the settings page, and the tests
    # that pin the cold-start and window rules.
    "adaptiveCadence": read("app/src/main/java/com/marbleng/app/core/AdaptiveProbeCadence.kt"),
    "sampleWindows": read("app/src/main/java/com/marbleng/app/core/RouteSampleWindows.kt"),
    "mtuCeiling": read("app/src/main/java/com/marbleng/app/core/ProtocolMtuCeiling.kt"),
    "jitterWindow": read("app/src/main/java/com/marbleng/app/jitter/JitterWindow.kt"),
    "jitterController": read("app/src/main/java/com/marbleng/app/jitter/SmartJitterController.kt"),
    "jitterWindowTest": read("app/src/test/java/com/marbleng/app/jitter/JitterWindowV238Test.kt"),
    "jitterPolicyTest": read(
        "app/src/test/java/com/marbleng/app/jitter/JitterPolicyV238Test.kt"
    ),
    "sampleWindowsTest": read(
        "app/src/test/java/com/marbleng/app/core/RouteSampleWindowsV238Test.kt"
    ),
    "routePickerTest": read(
        "app/src/test/java/com/marbleng/app/core/NotificationRoutePickerV238Test.kt"
    ),
    "pressureGateTest": read(
        "app/src/test/java/com/marbleng/app/core/TcpInfoPressureGateV238Test.kt"
    ),
    "failoverTrustTest": read(
        "app/src/test/java/com/marbleng/app/core/FailoverTrustPolicyV238Test.kt"
    ),
    "goTelemetryTest": read("native/xraypatch/marble_telemetry_linux_test.go"),
    "jitterSettingsPage": read("app/src/main/java/com/marbleng/app/ui/SettingsJitterPages.kt"),
    "v238Doc": read("docs/SMART_JITTER_AND_LINK_REMEDIATION_V238.md"),
    # MARBLE_MULTI_SOURCE_ROUTING_V212 — the geo source set, the curated domestic knowledge, the
    # routing engine that reads both, and the three tests that pin them.
    "geoRegistry": read("app/src/main/java/com/marbleng/app/core/GeoAssetRegistry.kt"),
    "geoIndex": read("app/src/main/java/com/marbleng/app/core/GeoAssetIndex.kt"),
    "precisionPack": read("app/src/main/java/com/marbleng/app/core/IranPrecisionPack.kt"),
    "routingEngine": read("app/src/main/java/com/marbleng/app/core/RoutingEngine.kt"),
    "geoRegistryTest": read(
        "app/src/test/java/com/marbleng/app/core/GeoAssetRegistryV212Test.kt"
    ),
    "precisionPackTest": read(
        "app/src/test/java/com/marbleng/app/core/IranPrecisionPackV212Test.kt"
    ),
    "multiSourceTest": read(
        "app/src/test/java/com/marbleng/app/core/MultiSourceRoutingV212Test.kt"
    ),
    "multiSourceDoc": read("docs/MULTI_SOURCE_ROUTING_V212.md"),
    # MARBLE_HOME_PING_CONTROLS_V212 / MARBLE_SERVER_TILE_PARITY_V212 / MARBLE_SURFACE_DEPTH_V212
    # — the three surface chapters of the same pass, and the test that pins their wiring.
    "homePingActionTest": read(
        "app/src/test/java/com/marbleng/app/model/HomePingControlsV212Test.kt"
    ),
    "homePingControlsDoc": read("docs/HOME_PING_CONTROLS_V212.md"),
    "serverTileParityDoc": read("docs/SERVER_TILE_PARITY_V212.md"),
    # MARBLE_NATIVE_ANDROID_V213 — the native chapter: the platform's measurement table and its
    # component set, the critique that named the seven surfaces, the chapter that answers them and
    # the test that pins both halves. Named `nativeUi`, not `native`: that key is the Go/C++ side.
    "nativeUiDoc": read("docs/NATIVE_ANDROID_V213.md"),
    "nativeCritiqueDoc": read("docs/APPEARANCE_CRITIQUE_V213.md"),
    "surfaceDepthDoc": read("docs/SURFACE_DEPTH_V212.md"),
    # MARBLE_M3_EXPRESSIVE_V240 — the one-place expressive design system (theme package +
    # components) replaced the old iOS theme files; the invariants below pin its tokens.
    "marbleTheme": read("app/src/main/java/com/marbleng/app/ui/theme/MarbleTheme.kt"),
    "marbleColor": read("app/src/main/java/com/marbleng/app/ui/theme/MarbleColor.kt"),
    "marbleType": read("app/src/main/java/com/marbleng/app/ui/theme/MarbleType.kt"),
    "marbleComponents": read("app/src/main/java/com/marbleng/app/ui/MarbleComponents.kt"),
    "uiFormatters": read("app/src/main/java/com/marbleng/app/ui/UiFormatters.kt"),
    "homeScreen": read("app/src/main/java/com/marbleng/app/ui/HomeScreen.kt"),
    "serversScreen": read("app/src/main/java/com/marbleng/app/ui/ServersScreen.kt"),
    "serversDeck": read("app/src/main/java/com/marbleng/app/core/ServersDeck.kt"),
    "serversDeckTest": read("app/src/test/java/com/marbleng/app/core/ServersDeckV243Test.kt"),
    "serverRowTest": read("app/src/test/java/com/marbleng/app/ui/ServerRowLayoutV242Test.kt"),
    "serversDeckDoc": read("docs/SERVERS_DECK_V243.md"),
    # MARBLE_SERVERS_ATLAS_V244 — the atlas: the pure rail/flag/row model, the page that draws it,
    # the test that pins it and the chapter that records the twelve-seat review.
    "serversAtlas": read("app/src/main/java/com/marbleng/app/core/ServersAtlas.kt"),
    "serversAtlasTest": read("app/src/test/java/com/marbleng/app/core/ServersAtlasV244Test.kt"),
    "serversAtlasDoc": read("docs/SERVERS_ATLAS_V244.md"),
    "serverForms": read("app/src/main/java/com/marbleng/app/ui/ServerFormsAndDetailPages.kt"),
    # MARBLE_IP_IDENTITY_V251 — the fourth tab is the IP page, not a user-chosen shortcut. The
    # addresses it draws are computed in `IpAddressBook`, drawn in `IpIdentityScreen`, and swept in
    # the repository from three planes: the device, the exit, and a witness per family.
    "ipIdentityScreen": read("app/src/main/java/com/marbleng/app/ui/IpIdentityScreen.kt"),
    "ipAddressBook": read("app/src/main/java/com/marbleng/app/model/IpAddressBook.kt"),
    "ipEchoProbe": read("app/src/main/java/com/marbleng/app/core/IpEchoProbe.kt"),
    "ipIdentityTest": read("app/src/test/java/com/marbleng/app/model/IpIdentityV251Test.kt"),
    "ipEchoTest": read("app/src/test/java/com/marbleng/app/core/IpEchoProbeV251Test.kt"),
    "settingsScreen": read("app/src/main/java/com/marbleng/app/ui/SettingsScreen.kt"),
    "settingsConnection": read("app/src/main/java/com/marbleng/app/ui/SettingsConnectionPages.kt"),
    "settingsRouting": read("app/src/main/java/com/marbleng/app/ui/SettingsRoutingPages.kt"),
    "settingsTesting": read("app/src/main/java/com/marbleng/app/ui/SettingsTestingPages.kt"),
    "settingsAppearance": read("app/src/main/java/com/marbleng/app/ui/SettingsAppearancePages.kt"),
    "settingsSystem": read("app/src/main/java/com/marbleng/app/ui/SettingsSystemPages.kt"),
    "marbleModals": read("app/src/main/java/com/marbleng/app/ui/MarbleModals.kt"),
    "glyphArt": read("app/src/main/java/com/marbleng/app/ui/MarbleGlyphArt.kt"),
    "marbleTest": read("app/src/test/java/com/marbleng/app/ui/MarbleExpressiveThemeTest.kt"),
    "colorsXml": read("app/src/main/res/values/colors.xml"),
    "stylesXml": read("app/src/main/res/values/styles.xml"),
    # MARBLE_NETWORK_COUNCIL_V236 — the twelve-expert scanner: the pure judgement, the one file
    # that touches Android, the persisted verdict, the page, the test and the chapter.
    "council": read("app/src/main/java/com/marbleng/app/core/NetworkCouncil.kt"),
    "councilScanner": read("app/src/main/java/com/marbleng/app/core/NetworkScanner.kt"),
    "councilReport": read("app/src/main/java/com/marbleng/app/core/CouncilReport.kt"),
    "councilPage": read("app/src/main/java/com/marbleng/app/ui/SettingsNetworkCouncilPages.kt"),
    "councilTest": read("app/src/test/java/com/marbleng/app/core/NetworkCouncilV236Test.kt"),
    "councilDoc": read("docs/NETWORK_COUNCIL_SCANNER_V236.md"),
    # MARBLE_EXPRESSIVE_SHELL_V241 — the redesign the audit asked for: one connect control, a
    # live traffic graph, health capsules, a quick-log overlay, three presets, air instead of
    # hairlines and a dock that leaves while the page moves. Model, UI, test, chapter, the four
    # screens the rules land on, and the one file the quick log reads.
    "shellModel": read("app/src/main/java/com/marbleng/app/model/ExpressiveShell.kt"),
    "shellUi": read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveShell.kt"),
    "shellTest": read("app/src/test/java/com/marbleng/app/model/ExpressiveShellV241Test.kt"),
    "shellDoc": read("docs/EXPRESSIVE_SHELL_V241.md"),
    "shellShape": read("app/src/main/java/com/marbleng/app/ui/theme/MarbleShape.kt"),
    "settingsAppearance": read(
        "app/src/main/java/com/marbleng/app/ui/SettingsAppearancePages.kt"
    ),
    # MARBLE_LIQUID_DOCK_V245 — the bottom bar became a floating glass pill: the geometry/physics/
    # optics model, the composable that draws it, the JVM arithmetic, the inflated pill and the
    # chapter.
    "liquidDockModel": read("app/src/main/java/com/marbleng/app/model/LiquidDock.kt"),
    "liquidDockUi": read("app/src/main/java/com/marbleng/app/ui/MarbleLiquidDock.kt"),
    "liquidDockTest": read("app/src/test/java/com/marbleng/app/model/LiquidDockV245Test.kt"),
    "liquidDockUiTest": read("app/src/test/java/com/marbleng/app/ui/MarbleLiquidDockV245Test.kt"),
    "liquidDockDoc": read("docs/LIQUID_DOCK_V245.md"),
    # MARBLE_LIQUID_GLASS_LENS_V247 — V245's lens magnified one icon; V247 projects the whole row
    # through a clipped aperture. The optic, its model, its arithmetic test, the inflated bar and
    # the chapter are separate required files.
    "liquidGlassBar": read("app/src/main/java/com/marbleng/app/ui/LiquidGlassBottomBar.kt"),
    "liquidGlassLens": read("app/src/main/java/com/marbleng/app/model/LiquidGlassLens.kt"),
    "liquidGlassLensTest": read("app/src/test/java/com/marbleng/app/model/LiquidGlassLensV248Test.kt"),
    "liquidGlassBarTest": read("app/src/test/java/com/marbleng/app/ui/LiquidGlassBottomBarV248Test.kt"),
    "liquidGlassDoc": read("docs/LIQUID_GLASS_LENS_V248.md"),
    # MARBLE_PLAIN_VOICE_V246 — the ghost text behind the ping (the swipe reveal drawn through a
    # selected row) and the plain-language pass over Settings: the rule, its test and the chapter.
    "plainVoice": read("app/src/main/java/com/marbleng/app/model/PlainVoice.kt"),
    # MARBLE_HOME_QUIET_V259 — Home's calm furniture: the stage, the warm-up row and the studio's
    # preview strip. One file, so "where is the stage drawn" has one answer.
    "homeStudioUi": read("app/src/main/java/com/marbleng/app/ui/MarbleHomeStudio.kt"),
    "homeHeroUi": read("app/src/main/java/com/marbleng/app/ui/MarbleHomeHero.kt"),
    "homeQuiet": read("app/src/main/java/com/marbleng/app/model/HomeQuiet.kt"),
    # MARBLE_SERVER_PLAN_CARDS_V260 — the plan arithmetic (quota, calendar days, Jalali date, tones),
    # the plate the Servers card draws from it, and About in its reviewed shape.
    "planStatus": read("app/src/main/java/com/marbleng/app/model/PlanStatus.kt"),
    "planCards": read("app/src/main/java/com/marbleng/app/ui/MarblePlanCards.kt"),
    "planTest": read("app/src/test/java/com/marbleng/app/model/PlanStatusV260Test.kt"),
    "planUiTest": read("app/src/test/java/com/marbleng/app/ui/DesignPassV260Test.kt"),
    "about": read("app/src/main/java/com/marbleng/app/ui/AboutScreen.kt"),
    "plainVoiceTest": read("app/src/test/java/com/marbleng/app/model/PlainVoiceV246Test.kt"),
    "plainVoiceDoc": read("docs/PLAIN_VOICE_V246.md"),
}

workflow_sources = "\n".join(
    path.read_text(encoding="utf-8")
    for path in sorted((ROOT / ".github" / "workflows").glob("*.yml"))
)

checks = []

def check(name: str, condition: bool) -> None:
    checks.append((name, bool(condition)))

def _fun_body(source: str, signature: str) -> str:
    """Body of the first function whose source contains `signature`, up to its closing brace."""
    if signature not in source:
        return ""
    return source.split(signature, 1)[1].split("\n}", 1)[0]

def integer_constant(text: str, name: str) -> int:
    match = re.search(rf"\b{name}\s*=\s*([0-9_]+)", text)
    if not match:
        raise AssertionError(f"missing numeric constant {name}")
    return int(match.group(1).replace("_", ""))

def action_uses_minimum(text: str, action: str, minimum_major: int) -> bool:
    versions = re.findall(rf"uses:\s*{re.escape(action)}@v([0-9]+)\b", text)
    return bool(versions) and all(int(version) >= minimum_major for version in versions)

def cache_dependency_paths(source: str) -> set:
    """Every path a `setup-go` cache is keyed on, in either the inline or the block form.

    MARBLE_SINGBOX_ANDROID_CLI_CRASH_V157 made this a parser instead of a substring test: the
    build now caches two pinned Go modules (Xray and the sing-box source it compiles), which the
    inline form cannot express. Matching a literal string would have failed the moment the second
    core was added, and matching a bare filename would have passed even if the cache stopped being
    keyed on it at all.
    """
    lines = source.splitlines()
    paths = set()
    for index, line in enumerate(lines):
        stripped = line.strip()
        if not stripped.startswith("cache-dependency-path:"):
            continue
        indent = len(line) - len(line.lstrip())
        inline = stripped.split(":", 1)[1].strip()
        if inline and inline not in {"|", "|-", ">", ">-"}:
            paths.update(part for part in re.split(r"[\s,]+", inline) if part)
            continue
        for follow in lines[index + 1:]:
            if not follow.strip():
                continue
            if len(follow) - len(follow.lstrip()) <= indent:
                break
            paths.add(follow.strip().lstrip("-").strip())
    return paths

# Lifecycle and application boundaries.
check(
    "diagnostics installed before repository construction",
    files["app"].find("RuntimeDiagnostics.install") < files["app"].find("XrayManager("),
)
check("VPN consent preserves source identity", "KEY_PENDING_PROFILE_SOURCE" in files["main"])
check("SAF import runs on IO dispatcher", "withContext(Dispatchers.IO)" in files["main"])
check("SAF import has a hard size cap", "MAX_IMPORT_BYTES" in files["main"])
check(
    "old unbounded MainActivity readText is gone",
    "bufferedReader()?.use { it.readText() }" not in files["main"],
)

# Repository / persistence / exact Library identity.
check("exact last route is persisted", "setLastProfileRef(p.id, p.subscriptionId)" in files["repo"])
check("remembered route stores source id", "lastProfileSourceId" in files["store"])
check("source-aware profile lookup exists", "fun profile(id: String, sourceId: String? = null)" in files["repo"])
check("active provider row survives refresh", "active-profile-preserved-on-refresh" in files["repo"])
# MARBLE_SERVERS_LANGUAGE_V114 — "Library nodes" is "servers" everywhere the user can read it,
# including this guard message; the invariant is the guard, not the old wording.
check("server deletion is disconnected-only", "Disconnect before deleting servers" in files["repo"])
check("source deletion is disconnected-only", "Disconnect before deleting a subscription source" in files["repo"])

# Management plane.
check("Android cleartext is disabled", 'cleartextTrafficPermitted="false"' in files["security"])
check("subscription policy is HTTPS only", "isHttpsSubscriptionUrl" in files["repo"])
check("subscription payload is bounded", "MAX_SUBSCRIPTION_BYTES" in files["repo"])
check(
    "HTTPS redirects cannot downgrade",
    "Subscription redirect left HTTPS" in files["repo"] + files["dpiFetch"],
)
check("DPI-aware subscription fetch is wired", "DpiAwareFetcher.fetch" in files["repo"])
check("GitHub raw uses jsDelivr mirror", "cdn.jsdelivr.net/gh" in files["dpiFetch"])
check(
    "connection access is contextual and ordered",
    "missingConnectionPermissions" in files["main"]
    and "ConnectionPermissionDialog" in files["main"]
    and all(step in files["permissions"] for step in ("VPN", "NOTIFICATIONS"))
    and "BATTERY" not in files["permissions"]
)

# MARBLE_HOME_STYLE_TRIM_V121 — three presentations of one connection surface.
# Parametric and Bioluminescent were removed from the product: they are not modelled, not
# implemented, not translated and not reachable anywhere.
home_styles = ("IOS_SLIDER", "IOS_FLOATING", "IOS_EMBOSSED", "IOS_MODULAR")
retired_home_styles = ("BIOLUMINESCENT", "PARAMETRIC")
check(
    "connection ping is one-shot and never a background timer",
    "fun measureConnectionPing()" in files["repo"]
    and "connectionPingInFlight" in files["repo"]
    and "enum class ConnectionPingState" in files["models"]
    and "ConnectionPingState.FAILED" in files["repo"],
)

# MARBLE_HOME_THEME_TWO_DEFAULT_V160 / MARBLE_ROUTE_ATELIER_V207 — every presentation is modelled and
# reachable, and the product default is named exactly once so the model, the store and the parser
# cannot disagree about it. V160 set that name to Theme 2 (Floating); V207 moved it to the route
# presentation, and the check moved with it — what it pins is the SHAPE of the rule (one name, read by
# the store and the parser, with a dispatcher behind it), not which theme happens to hold it today.
# A default may be moved; a presentation may not be orphaned by the move. Theme 2 keeps its id, its
# implementation and its reachability, because an install that chose it must still find it.
# A first launch opens on the default; an install that chose a presentation keeps the choice, so
# the store must ask whether a value was ever written instead of handing a default to getString.
check(
    "a first launch is the only thing the Home-style default applies to",
    'prefs.getString("homeStyle", null)' in files["store"]
    and "HomeStyle.IOS_SLIDER.id) ?: HomeStyle.IOS_SLIDER.id" not in files["store"],
)
check(
    "a first launch is the only thing the typeface default applies to",
    'prefs.getString("fontFamily", null)' in files["store"]
    and "AppFont.VAZIR.id) ?: AppFont.VAZIR.id" not in files["store"],
)
# MARBLE_SIGNATURE_STUDIO_REMOVED_V143 — the Signature studio product surface is gone from every
# layer: no UI file, no model type, no persisted setting, no composer wiring, no translation.
# Home carries no legacy Signature swppers or server-card settings; the presentation is chosen
# in Settings and server selection stays shared between Home and the Servers page.
check(
    "selected-server endpoint ping is one-shot with failure kinds",
    "fun measureSelectedPing()" in files["repo"]
    and "selectedPingInFlight" in files["repo"]
    and "fun measureHomePing()" in files["repo"]
    and "classifyPingFailure(" in files["repo"],
)
check(
    "dragged Signature floating-button position state is gone",
    "rememberProFabPosition" not in files["repo"]
    and "setProFabPosition" not in files["store"]
    and "proFabPosition" not in files["repo"],
)

# MARBLE_HOME_PING_RESCUE_V112 — the Home ping is a multi-mode ladder, not three 204 domains.
check(
    "connected Home ping runs the configured probe method through the live SOCKS port",
    "RouteProbe.measureUnified(" in files["repo"]
    and "settings.probeMethod" in files["repo"]
    and "home-connection-ping" in files["repo"]
    and "SocksHttpClient.get(" not in files["repo"],
)
# MARBLE_PING_USER_TAPPED_ONLY_V143 — ping is a one-shot user action. The bounded ladder still
# lives in the repository; the UI never arms a background probe.

# MARBLE_SEAMLESS_LOOPS_V112 — loop restarts must be invisible.

# MARBLE_HOME_PING_AUTOFIT_V112 — the ping can never overflow its readout.

# MARBLE_SYSTEM_FONT_V112 — the device typeface is a first-class choice; Persian stays Vazir.

# MARBLE_NIGHT_OUTLINES_V112 — dark-theme frame personality is a user choice.

# MARBLE_BILINGUAL_V110 â€” English/Persian with a device-locale default.
check(
    "product is bilingual with a device-locale default",
    "enum class AppLanguage" in files["models"]
    and "SYSTEM" in files["models"]
    and "appLanguage" in files["store"]
    and "ProvideMarbleLanguage(" in files["strings"]
    and "ProvideMarbleLanguage(repo.settings.appLanguage)" in files["marbleApp"],
)
check(
    "Persian selection mirrors the layout direction",
    "LocalLayoutDirection provides direction" in files["strings"]
    and "LayoutDirection.Rtl" in files["strings"],
)
check(
    "both languages define the same string surface",
    "EnglishStrings = MarbleStrings(" in files["strings"]
    and "PersianStrings = MarbleStrings(" in files["strings"]
    and files["strings"].count("language = MarbleLanguage") >= 2,
)
check(
    "release packaging requires a stable signer",
    "signing.properties" in files["gradle"]
    and "unsigned APKs are not installable" in files["gradle"]
    and "apksigner" in files["build"],
)
# MARBLE_SETTINGS_TREE_V215 — the flags no screen read are removed from the model and the store.
check(
    "V215 retired Home flags and the expert switch are gone from model and store",
    all(
        name not in files["models"] and name not in files["store"]
        for name in (
            "homeShowRouteRibbon",
            "homeShowServerSelector",
            "homeShowSummaryMetrics",
            "homeShowQuickActions",
            "homeShowIranMode",
            "homeShowRouteDetails",
            "rememberLast",
            "iranModeNotify",
            "expertMode",
        )
    ),
)
check("no legacy chainEnabled resurrects the fragment dialers", "chainEnabled" not in files["dpiPolicy"])
check(
    "tunnel management helper rejects cleartext",
    "Only HTTPS management requests are allowed while a tunnel is active" in files["socks"],
)

# Xray / HEV ownership and temporary instances.
check("Xray lifecycle generation guard exists", "lifecycleGeneration" in files["xray"])
check("temporary Xray port allocator exists", "reservedTemporaryPorts" in files["xray"])
check("temporary callback receives allocated port", "block(actualPort)" in files["xray"])
check("Benchmark consumes allocated live port", "{ livePort ->" in files["bench"])
check("real Xray Rank has no TCP-only rejection", 'failureReason = "tcp-precheck"' not in files["bench"])
check("Xray live log rotates per connection", "beginLiveLogSession()" in files["xray"])
check(
    "native builder verifies Marble JNI symbols",
    "Java_com_marbleng_app_nativebridge_HevTunnel_run" in files["native"],
)
check(
    "native bridge dependency is verified",
    "libmarbleng.so -> libhev-socks5-tunnel.so" in files["native"],
)

# DNS, routing and identity.
check(
    "endpoint bootstrap is encrypted local DoH and fails closed without a family-compatible peer",
    "https+local://${dnsHostLiteral(ip)}/dns-query" in files["hardener"]
    and "configuredBootstrapIps.filter { resolverFamilyAllowed(it) }" in files["hardener"]
    and "require(bootstrapIps.isNotEmpty())" in files["hardener"]
    and "dnsPlan.preference != IpFamilyPreference.IPV6_ONLY" in files["hardener"],
)
check("ordinary Xray DNS has no plaintext tcp53 fallback", '"tcp://$ip:53"' not in files["hardener"])
# MARBLE_RESOLVER_EVIDENCE_V134 — serial failover is the default, not an absolute. Racing every
# encrypted resolver costs fan-out, so it may only be armed by attributed evidence that an endpoint
# in the emitted list is decisively failing. The default-off half of this invariant is pinned by
# DnsDeadlineConfigTest, which hardens with plain AppSettings and asserts a serial resolver graph.
check(
    "Xray encrypted DNS races only on attributed resolver-failure evidence",
    'put("enableParallelQuery", dnsParallelQuery)' in files["hardener"]
    and "val dnsParallelQuery = settings.adaptiveDnsEnabled &&" in files["hardener"]
    and "settings.measuredDnsParallel" in files["hardener"]
    and "fun parallelQueryJustified(" in files["resolverPolicy"]
    and "parallelQueryJustified(" in files["intel"],
)
check(
    "resolver failures are attributed to the endpoint the core named",
    "fun endpointOf(line: String): String?" in files["resolverPolicy"]
    and "ResolverFailureClassifier.isDnsRelated(line)" in files["resolverPolicy"],
)
check(
    "resolver demotion decays, is time-bounded, never deletes a resolver and rotates healthy first",
    # MARBLE_IRAN_AWARE_PING_RESOLVERS — order() now rotates the healthy part of the pool per
    # 10-minute epoch (anti-DPI discipline) while demoted endpoints still always stay last and a
    # list where every candidate is failing still returns unchanged.
    "DECAY_HALF_LIFE_MS" in files["resolverPolicy"]
    and "DEMOTE_TTL_MS" in files["resolverPolicy"]
    and "fun order(" in files["resolverPolicy"]
    and "if (healthy.isEmpty()) return distinct" in files["resolverPolicy"]
    and "rotated + failing" in files["resolverPolicy"],
)
check(
    "the emitted resolver list is ordered by attributed runtime evidence",
    "measuredDnsDemotedEndpoints" in files["models"]
    and "measuredDnsDemotedEndpoints" in files["hardener"]
    and "demoteLast(" in files["hardener"]
    and "recordResolverEvidence" in files["intel"],
)
check(
    "resolver health is reported as a rate over the session window, not a raw total",
    "ResolverEvidencePolicy.window(" in files["bug"]
    and "perMinute" in files["bug"],
)
check(
    "throwaway measurement cores inherit the measured link deadlines",
    files["xray"].count("link: LinkEvidence") >= 2
    and "benchmarkSettings, link" in files["xray"],
)
check(
    "acceleration trials budget themselves from the measured link",
    "LinkDeadlinePolicy.tuningTrialTimeoutMs" in files["tuner"]
    and "LinkDeadlinePolicy.tuningPassBudgetMs" in files["tuner"],
)
check(
    "an acceleration pass that never ran cannot escalate the transport backoff",
    "NOT_ATTEMPTED" in files["backoffPolicy"]
    and "TurboBackoffPolicy.Cause.NOT_ATTEMPTED" in files["vpn"],
)
check(
    "link evidence merges conservatively instead of guessing",
    "fun conservativeOf(other: LinkEvidence): LinkEvidence" in files["deadlinePolicy"]
    and "fun linkEvidenceFor(" in files["intel"],
)
check(
    "the resident diagnostics ring is bounded by size, not only by count",
    "RING_MAX_CHARS" in files["diag"]
    and "ringChars" in files["diag"]
    and "while (ring.size > RING_CAPACITY || ringChars > RING_MAX_CHARS)" in files["diag"],
)
check(
    "adaptive resolver test sends a real DNS wire query",
    'application/dns-message' in files["intel"]
    and '"POST"' in files["intel"]
    and "dnsQuery" in files["intel"],
)
check(
    "built-in DNS is routed through selected proxy",
    '.put("inboundTag", JSONArray().put("xgc-dns"))' in files["hardener"]
    and '.put("outboundTag", firstTag)' in files["hardener"],
)
check(
    "Identity Guard prevents arbitrary route rotation",
    "continuousOptimizerEnabled = false" in files["identity"],
)

# Marble engine relationships: assert math/ordering, not stale historical exact values.
normal = integer_constant(files["vpn"], "ROUTE_PROBE_INTERVAL_TICKS")
degraded = integer_constant(files["vpn"], "ROUTE_DEGRADED_PROBE_TICKS")
heavy = integer_constant(files["vpn"], "ROUTE_HEAVY_PROBE_TICKS")
rtt_window = integer_constant(files["vpn"], "ROUTE_WINDOW_SIZE")
burst = integer_constant(files["vpn"], "LIVE_RTT_BURST_SAMPLES")
failures = integer_constant(files["vpn"], "PROBE_FAILURES_BEFORE_RECOVERY")

check("degraded probe cadence is faster", 1 <= degraded < normal)
check("heavy-traffic probing is slower", heavy > normal)
check(
    # MARBLE_PROBE_TARGET_WINDOWS_V238 — the per-target windows replace the single legacy ring;
    # a miss is still recorded, as the -1 outcome published into the measured host's window.
    "route outcome window records misses",
    "routeSampleWindows" in files["vpn"]
    and "RouteSampleWindows" in files["vpn"]
    and "publishRollingOutcome(" in files["vpn"]
    and "-1" in files["vpn"],
)
check(
    "live RTT rotates provider-diverse literal targets",
    "JITTER_PROBE_TARGETS" in files["vpn"]
    and "1.1.1.1" in files["vpn"]
    and "8.8.8.8" in files["vpn"]
    and "9.9.9.9" in files["vpn"],
)
check(
    "live RTT never publishes SOCKS CONNECT setup as ping",
    "socks-connect-estimate" not in files["vpn"]
    and "SocksHttpClient.connectLatency(" not in files["vpn"],
)
check(
    "live RTT has certificate-verified domain fallback",
    "LIVE_DOMAIN_RTT_TARGETS" in files["vpn"]
    and "SocksHttpClient.tunnelRttBatch(" in files["vpn"],
)
check(
    "Iran auto-fragment is transport-aware",
    "MARBLE_TRANSPORT_AWARE_FRAGMENT_V50" in files["shield"]
    and '"1-5"' not in files["shield"],
)
check(
    "upload-only HEV stalls need route confirmation",
    "confirmRouteUnavailable" in files["vpn"]
    and "datapath-stall-suspected" in files["vpn"]
    and "datapath-stalled-confirmed" in files["vpn"],
)
check(
    "quality uses success and tail evidence",
    "successPercent" in files["repo"]
    and "tailLatencyMs" in files["repo"],
)
check("RTT burst fits rolling window", 2 <= burst <= rtt_window)
check("route recovery needs repeated failure evidence", failures >= 3)
check(
    "all VPN executors are shut down",
    all(
        value in files["vpn"]
        for value in (
            "timerWorker.shutdownNow()",
            "monitorWorker.shutdownNow()",
            "controlWorker.shutdownNow()",
            "connectionWorker.shutdownNow()",
        )
    ),
)

# Intelligence / Turbo / protocol bridges.
check("benchmark feeds persistent intelligence", "recordBenchmark" in files["bench"])
check("Turbo uses Xray callback live port", "{ livePort ->" in files["tuner"])
check("optimizer has switch cooldown", "optimizerSwitchCooldownSec" in files["optimizer"])
check("intelligence exposes health snapshot", "healthSnapshot" in files["intel"])
check(
    "intelligence learns jitter with schema migration",
    "jitter_ewma" in files["intel"] and "oldVersion < 2" in files["intel"],
)
check(
    "intelligence applies conservative confidence",
    "val wilson" in files["intel"] and "effectiveFailureStreak" in files["intel"],
)
check(
    "SSH is a real bridge, not fake Xray protocol",
    "ManualProtocol.SSH" in files["manual"]
    and "class SshTransportManager" in files["ssh"],
)
check("SOCKS HTTPS verifies endpoint identity", "endpointIdentificationAlgorithm" in files["socks"])
check("UDP probe validates STUN transaction", "STUN transaction mismatch" in files["udp"])

# Diagnostics.
check("Bug Finder classifies resolver health", "MARBLE_RESOLVER_HEALTH_V38" in files["bug"])
check(
    "Bug Finder detects missing live quality evidence",
    "MARBLE_LIVE_METRIC_OBSERVABILITY_V47" in files["bug"],
)
check(
    "Bug Finder distinguishes verified RTT from legacy estimates",
    "MARBLE_VERIFIED_EVIDENCE_CLASSIFICATION_V50" in files["bug"],
)
check(
    "privacy audit compares proxy and Android underlay",
    "underlayIp" in files["privacy"]
    and "network.openConnection" in files["privacy"],
)
check(
    "privacy audit reports separate IP and DNS scores",
    "ipLeakScore" in files["privacy"]
    and "dnsLeakScore" in files["privacy"],
)
check("diagnostics queue is bounded", "ArrayBlockingQueue" in files["diag"])
check("diagnostics redaction exists", "fun redact" in files["diag"])
check(
    "Bug Finder reports passive and external leak scores separately",
    "Passive leak containment" in files["bug"]
    and "External anti-leak audit" in files["bug"]
    and "ipLeakScore" in files["bug"],
)

# UI / Home.
# MARBLE_ROUTING_SEPARATE_V143 — Routing is its own dedicated Settings page and the Home->Routing
# deep link jumps straight to it without mutating Expert mode.
# MARBLE_SMOOTH_CLOCK_V193 / MARBLE_ROUTE_ATELIER_V207 — V193 bounded an endless name scroller to
# three passes, which fixed the frame cost and kept the usability defect: a row whose name moves is a
# row a user cannot compare, and several of them starting two seconds apart turned the Servers page
# into signage. V207 took the marquee off the list row entirely (two settled lines, ellipsis; the full
# name stays readable and copyable in the detail sheet). The invariant is the one the product actually
# promises now: no text scrolls inside a Servers row, and no unused scroller import is left behind.
# MARBLE_PROBE_METHODS_V151 — the product exposes exactly three measurements: Real delay (a real
# page through the tunnel, PattNG's real ping), TCP ping (the port answers, PattNG's tcping) and
# URL test (the delay the running sing-box extended core measured for its own outbound).
#
# The five retired methods are checked for by *name*, in the enum body only: their names still
# appear in Models.kt prose, because the reason each one was removed is part of the record.
probe_method_enum = files["models"].split("enum class ProbeMethod {", 1)[1].split("\n}", 1)[0]
check(
    "product ping methods are exactly the V151 three",
    "enum class ProbeMethod {" in files["models"]
    and "REAL_DELAY" in probe_method_enum
    and "TCP_PING" in probe_method_enum
    and "URL_TEST" in probe_method_enum
    and not any(
        retired in probe_method_enum
        for retired in ("HYBRID", "TUNNEL", "TCP_CONNECT", "TCP_RECOMMENDED", "HTTP_GET", "HTTP_HEAD", "ICMP", "DNS")
    ),
)
check(
    "no production code still selects a retired ping method",
    not any(
        "ProbeMethod." + retired in files[key]
        for retired in ("HYBRID", "TUNNEL", "TCP_CONNECT", "TCP_RECOMMENDED", "HTTP_GET", "HTTP_HEAD", "ICMP", "DNS")
        for key in ("repo", "bench", "probe", "settingsTesting", "settingsScreen", "vpn", "store", "models")
    ),
)
# MARBLE_URLTEST_SINGBOX_ONLY_V156 — the URL test is sing-box extended's own delay controller and
# nothing else. The Xray look-alike (a Kotlin HTTPS HEAD through Xray's SOCKS inbound) measured
# something different behind the same label, so the same server reported two incomparable numbers
# depending on the selected core. The method now refuses on any engine that does not own it, and
# Settings stops offering it there.
# ───────────────────────────────────────────────────────────────────────────────────────────────
# MARBLE_PING_FALSE_FAILED_V159 — URL test and Real delay both worked, yet occasionally published
# a healthy server as FAILED. Two budget defects: the URL test shared ONE deadline across its
# fallback targets (the coldest request ate the whole timeout and the fallbacks starved), and the
# two Real-delay Home paths fetched a single origin while the Rank sweep walked every DelayTest
# candidate. ProbeTargetWalk now owns one shared walk with a full budget per target.
# ───────────────────────────────────────────────────────────────────────────────────────────────

check(
    "the URL test never shares one deadline across its fallback targets again",
    "private fun testTargets(" not in files["singBox"]
    and "val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos" not in files["singBox"]
    and "ProbeTargetWalk.urlTest(urls, timeoutMs) { url, budget -> child.delay(url, budget) }" in files["singBox"]
    and "ProbeTargetWalk.urlTest(urls, timeoutMs) { url, budget -> urlTestLive(" in files["singBox"]
    # The spawn-storm mercy: one retry when the child never came up, never for a measurement that ran.
    and "repeat(2) {" in files["singBox"]
    and "fun urlTestProfileTargets(profile: ProxyProfile" in files["singBox"],
)
check(
    "the walk itself is the honest budget: full per target, capped, interruptible",
    "object ProbeTargetWalk" in files["probeTargetWalk"]
    and "fun perTargetBudgetMs(timeoutMs: Int): Int" in files["probeTargetWalk"]
    and "timeoutMs.coerceIn(500, 30_000)" in files["probeTargetWalk"]
    and "MAX_TARGETS = 3" in files["probeTargetWalk"]
    and "SingBoxProcessSession.checkInterrupted()" in files["probeTargetWalk"]
    and "if (last.ok) return last" in files["probeTargetWalk"]
    and "if (measured.successPercent > 0) return measured" in files["probeTargetWalk"],
)
check(
    "Real delay walks every DelayTest candidate on both Home paths",
    "fun tunnelHttpsMeasureTargets(" in files["probe"]
    and "urls = DelayTest.candidates(settings.delayTestUrl)" in files["probe"]
    and "ProbeTargetWalk.realDelay(urls) { url ->" in files["probe"]
    and "val targets = DelayTest.candidates(probeSettings.delayTestUrl)" in files["repo"]
    and "RouteProbe.tunnelHttpsMeasureTargets(" in files["repo"]
    # One throwaway core walks every candidate; a measurement that ran is never respawned for.
    and "if (measured == null) attempt()" in files["repo"],
)
check(
    "the V159 transient-failure truth is pinned in unit tests",
    "class ProbeTransientTruthV159Test" in files["probeTransientTest"]
    and "aFallbackTargetReceivesTheFullBudgetAfterTheFirstTargetSpentItsOwn" in files["probeTransientTest"]
    and "realDelayHandsTheNextOriginTheSameBudgetWhenTheFirstIsSilent" in files["probeTransientTest"]
    and "aCancelledSweepStopsBeforeTheNextTarget" in files["probeTransientTest"]
    and "atMostThreeDistinctTargetsAreEverWalked" in files["probeTransientTest"],
)
# ───────────────────────────────────────────────────────────────────────────────────────────────
# MARBLE_PING_SPEED_V160 — Real delay and URL test had to get faster *without* changing what they
# measure, and the measurement itself had to survive a restart.
#
#  - Real delay paid the whole cold start of the route once per sample: SOCKS negotiation, TCP
#    through the tunnel and a TLS handshake, times the sample count. All samples now run on the
#    session the first one opened, with the quiet gap kept between them, which is what Rank has
#    done since V156 and what v2rayNG calls "attempt two reuses the same verified session".
#  - the URL test's readiness poll napped a flat 60 ms between probes, and the pool that carries
#    the spawns was a constant four whatever the device was.
#  - a ping was the only thing the product did not write down, so a restart showed a Servers list
#    with no latency anywhere.
# ───────────────────────────────────────────────────────────────────────────────────────────────

check(
    "Real delay takes every sample on one session and keeps the quiet gap between them",
    "samples = rounds," in files["probe"]
    # MARBLE_PING_SPEED_DIAL_V199 — the gap flows from the caller's speed dial now: the batch
    # call passes the dial-driven spacing whose DEFAULT is still the shipped
    # PingBudget.SAMPLE_SPACING_MS, so a caller without settings keeps the exact V160 pace.
    and "sampleSpacingMs: Long = PingBudget.SAMPLE_SPACING_MS" in files["probe"]
    and "spacingMs = sampleSpacingMs" in files["probe"]
    # The old per-round loop, verbatim: one fresh connection and one full handshake per sample.
    # (The quiet pause between samples still belongs to the other multi-sample methods, so the
    # assertion names the whole call shape instead of one of its tokens.)
    and "port = socksPort, url = url, samples = 1," not in files["probe"]
    # The gap has to exist and has to be interruptible, or a cancelled sweep waits out a nap.
    and "private fun quietGap(spacingMs: Long): Boolean" in files["socksClient"]
    and "if (spacingMs > 0L && !quietGap(spacingMs)) break" in files["socksClient"]
    # A one-sample run must not become twice as expensive on a dead node.
    and "val attempts = if (rounds > 1) CONSECUTIVE_FAILURES_BEFORE_ABANDON else 1" in files["probe"],
)
check(
    "the URL test stops napping between readiness probes",
    "var pollDelayMs = 4L" in files["singBoxSession"]
    and "Thread.sleep(minOf(pollDelayMs, left()).coerceAtLeast(1))" in files["singBoxSession"]
    and "pollDelayMs = (pollDelayMs * 2L).coerceAtMost(25L)" in files["singBoxSession"]
    and "Thread.sleep(minOf(60, left())" not in files["singBoxSession"],
)
check(
    "the measurement pool is sized by the device and never below the shipped floor",
    "object MeasurementCoreBudget" in files["coreBudget"]
    and "fun ceiling(cpus: Int, memoryClassMb: Int, lowRam: Boolean = false): Int" in files["coreBudget"]
    and "const val BASE = 4" in files["coreBudget"]
    and "grantMeasurementSlots(MeasurementCoreBudget.read(context))" in files["singBox"]
    and "xray.singBox?.measurementCoreCeiling ?: SingBoxManager.MAX_TEMPORARY_CORES" in files["bench"]
    and "class MeasurementCoreBudgetTest" in files["coreBudgetTest"],
)
check(
    "the last ping of every server survives a restart",
    "fun loadBenchmarks(): List<BenchmarkResult>" in files["store"]
    and "fun saveBenchmarks(v: List<BenchmarkResult>)" in files["store"]
    and "var benchmarks by mutableStateOf(rememberedBenchmarks())" in files["repo"]
    and "private fun rememberedBenchmarks(): List<BenchmarkResult>" in files["repo"]
    and "private fun persistBenchmarks()" in files["repo"]
    and "val measuredAtMs: Long = 0L" in files["models"]
    and "fun toJson() = JSONObject().apply {" in files["models"]
    and "class RememberedPingV160Test" in files["rememberedPingTest"],
)

# ───────────────────────────────────────────────────────────────────────────────────────────────
# MARBLE_PING_SPEED_DIAL_V199 — every ping measurement got a speed dial.
#
#  - the shipped default (dial off) runs every sweep about 1.5× the V160 baseline — the
#    "about 50 % faster" promise for all three methods — delivered as sweep width and sample
#    pacing, never as a shorter timeout or fewer samples;
#  - the dial is one object (PingSpeed), one pair of settings, one store round-trip, one
#    Settings control, and the sweep-width policy is one pure function with its own test.
# ───────────────────────────────────────────────────────────────────────────────────────────────

ping_speed_dial_test = read(
    "app/src/test/java/com/marbleng/app/model/PingSpeedTest.kt"
)
sweep_width_test = read("app/src/test/java/com/marbleng/app/core/SweepWidthTest.kt")
check(
    "the speed dial is one policy object with one ruler for default and manual speed",
    "object PingSpeed" in files["models"]
    and "const val DEFAULT_FACTOR = 1.5" in files["models"]
    and "const val MIN_PERCENT = 50" in files["models"]
    and "const val MAX_PERCENT = 200" in files["models"]
    and "fun factor(custom: Boolean, dialPercent: Int): Double" in files["models"]
    and "val pingSpeedCustom: Boolean = false" in files["models"]
    and "val pingSpeedPercent: Int = PingSpeed.DEFAULT_PERCENT" in files["models"]
    and "fun AppSettings.pingSpeedFactor(): Double" in files["models"]
    # The default is the dial's answer, not a stored percent: dial off always reads 1.5.
    and "PingSpeed.factor(pingSpeedCustom, pingSpeedPercent)" in files["models"],
)
check(
    "the dial scales sweep width and pacing, never the accuracy budget",
    # Width: the direct sweep pool scales through the accessor the sweep constructs its
    # settings with, clamped through the same PingBudget concurrency as a raw value.
    "(pingConcurrency * pingSpeedFactor()).roundToInt()" in files["models"]
    and "fun AppSettings.pingWorkers(): Int" in files["models"]
    # Pacing: the quiet gap scales with a burst-proof floor and a stall-proof ceiling.
    and "fun AppSettings.pingSampleSpacingMs(): Long" in files["models"]
    and "coerceIn(20L, 300L)" in files["models"]
    # The accuracy contract is untouched by the dial: samples and timeout read the raw fields.
    and "fun AppSettings.pingTimeoutMs(): Int = PingBudget.timeoutSec(pingTimeoutSec) * 1_000" in files["models"]
    and "fun AppSettings.pingSampleCount(): Int = PingBudget.samples(pingSamples)" in files["models"]
    # The batch deadline describes the pacing the prober will really use.
    and "perServerBudgetMs(timeoutSec: Int, samples: Int, spacingMs: Long)" in files["models"],
)
check(
    "the sweep-width policy is one pure function, tested from every side",
    "fun sweepWidth(" in files["bench"]
    and "xray.singBox?.measurementCoreCeiling ?: SingBoxManager.MAX_TEMPORARY_CORES" in files["bench"]
    # The native-child ceiling stays a memory decision: the dial never buys a child past it.
    and "tcpWorkers.coerceIn(1, singBoxCeiling.coerceIn(1, 64))" in files["bench"]
    # The Xray Real-delay pool scales with the dial from its old 2..4 envelope.
    and "val factor = if (speedFactor.isFinite()) speedFactor else 1.0" in files["bench"]
    and "val scaled = (base * factor).roundToInt()" in files["bench"]
    and "scaled.coerceIn(2, xrayChildCeiling.coerceIn(2, 8))" in files["bench"]
    and "class SweepWidthTest" in sweep_width_test,
)
check(
    "the device sizes the Xray Real-delay pool exactly like the sing-box pool",
    "val measurementCoreCeiling: Int =" in files["xray"]
    and "MeasurementCoreBudget.BASE + MeasurementCoreBudget.read(context)" in files["xray"],
)
check(
    "the dial reaches every multi-sample measurement and the anti-probing stagger",
    "pauseBetweenSamples(settings.pingSampleSpacingMs())" in files["probe"]
    and "sampleSpacingMs = settings.pingSampleSpacingMs()" in files["probe"]
    and "sampleSpacingMs = probeSettings.pingSampleSpacingMs()" in files["repo"]
    and "ProbeTargetPool.staggerProbe(staggerScale)" in files["reachability"],
)
check(
    "the speed dial is pinned by unit tests in both directions",
    "dialOffIsAlwaysTheShippedFasterDefault" in ping_speed_dial_test
    and "theDialNeverTouchesTheAccuracyBudget" in ping_speed_dial_test
    and "theQuietGapNeverBecomesABurstOrAStall" in ping_speed_dial_test
    and "nativeChildMeasurementsStayUnderTheDeviceCeiling" in sweep_width_test
    and "theXrayRealDelayPoolScalesWithTheDial" in sweep_width_test
    and "noInputEscapesTheLegalRanges" in sweep_width_test,
)

# ───────────────────────────────────────────────────────────────────────────────────────────────
# MARBLE_V156 — the share link is the authority, the URL test belongs to one engine, every bulk
# measurement can be cancelled, Real delay works with no tunnel up, and the Home header no longer
# repeats the session state next to the logo.
# ───────────────────────────────────────────────────────────────────────────────────────────────

check(
    "the share link, not the derived Xray JSON, leads the sing-box config",
    "candidateSet(" in files["singBoxBuilder"]
    and "settings.singBoxPreferParser" in files["singBoxBuilder"]
    and "STRATEGY_LINK_TRANSLATED" in files["singBoxBuilder"]
    and "ProxyParser.parseInput(link)" in files["singBoxBuilder"]
    # The writer must not quietly ignore the preference the Settings page exposes.
    and "singBoxPreferParser" in files["store"]
    and "aStoredNodeIsHandedToTheCoresOwnParserFirst" in files["linkAuthorityTest"]
    and "everyReaderIsOfferedSoOneRefusalCannotKillTheNode" in files["linkAuthorityTest"],
)

check(
    "routing is written once, for every reader, and never kills the engine",
    "routingIsIdenticalForEveryReaderOfTheSameNode" in files["linkAuthorityTest"]
    and "anUnbundledGeoRuleIsReportedInsteadOfKillingTheEngine" in files["linkAuthorityTest"]
    and "internal fun geoTag(ip: Boolean, raw: String): String?" in files["singBoxBuilder"]
    and "is not bundled for sing-box" not in files["singBoxBuilder"],
)

check(
    "every stored node is reconciled with the link it came from",
    "reconcileProfilesWithTheirLinks()" in files["repo"]
    and "private fun reconcileWithLink(" in files["repo"]
    and "SingBoxConfigBuilder.shareLink(profile)" in files["repo"]
    and "profile-link-reconcile" in files["repo"],
)

check(
    "Real delay measures with no tunnel up instead of reporting no-live-tunnel",
    "realDelayHook" in files["probe"]
    and "realDelayHook =" in files["repo"]
    and "installRealDelayHook()" in files["repo"]
    and "realDelayWithoutATunnelSaysSoOnlyWhenNoHookCanBuildOne" in files["probeTruthTest"]
    # The spawn-storm mercy that kept healthy nodes reporting xray-start/singbox-start.
    and "fun attempt(): Boolean = xray.temporary(" in files["bench"]
    and "if (spawned || times.isNotEmpty()) spawned else attempt()" in files["bench"],
)

check(
    "a measurement core skips only the overhead a measurement does not need",
    "validate: Boolean = true" in files["singBoxSession"]
    and "awaitApi: Boolean = true" in files["singBoxSession"]
    # MARBLE_SINGBOX_STARTUP_GATE_V162 — the controller is now a bounded phase of its own, and
    # whether it is *required* follows awaitApi, so a caller that never dials it never waits for
    # it. The measurement contract the rest of this check pins is otherwise untouched.
    and "requireController: Boolean = awaitApi" in files["singBoxSession"]
    and "probes.controller(apiPort, secret, remaining)" in files["singBoxSession"]
    and "validate = false" in files["singBox"]
    and "MAX_TEMPORARY_CORES" in files["singBox"]
    and "SingBoxManager.MAX_TEMPORARY_CORES" in files["bench"],
)


# The status word and its dot sat between the wordmark and the actions. `repo.state == "CONNECTED"`
# elsewhere in the file builds the evidence model the banner below reads; that stays. What must not
# come back is the header rendering a status word of its own.
# Comments are stripped first: the reason the status word was removed is recorded in the comment
# right where it used to be, and that prose must not read as the readout coming back.

# A legacy stored method must never crash the settings screen or measure something the product no
# longer offers: every retired name maps onto the honest replacement.
check(
    "stored legacy ping methods migrate onto a real one",
    '"HYBRID", "TCP_RECOMMENDED", "HTTP_GET", "HTTP_HEAD", "ICMP" -> ProbeMethod.REAL_DELAY' in files["store"]
    and '"TUNNEL" -> ProbeMethod.REAL_DELAY' in files["store"]
    and '"TCP_CONNECT" -> ProbeMethod.TCP_PING' in files["store"],
)

# MARBLE_SINGBOX_CORE_V151 — the second engine is a product surface, so its four moving parts have
# to agree: the pin, the packaging, the switch, and the page the user reads it on.
check(
    "sing-box extended is pinned in core-lock.json",
    '"singbox"' in files["coreLock"] and '"tag"' in files["coreLock"],
)
check(
    "the native build installs the sing-box binary",
    "libsingbox.so" in files["native"] and "sing-box" in files["native"],
)
check(
    "the engine switch is one setting and one decision point",
    "coreEngineId" in files["models"]
    and "coreEngineId" in files["store"]
    and "fun setCoreEngine(" in files["repo"]
    and "settings.coreEngine()" in files["vpn"]
    and "singBox.start(" in files["vpn"]
    and "xray.start(" in files["vpn"],
)
# sing-box 1.12 renamed the DNS server address key. `address` parses to nothing, so a config that
# still uses it fails every lookup at run time — long after any compiler has approved it.
check(
    "sing-box DNS servers use the 1.12 server key",
    '.put("server", host)' in files["singBoxBuilder"]
    and '.put("address"' not in files["singBoxBuilder"],
)

# MARBLE_SINGBOX_DNS_ACTION_V152 — the root cause of the shipped 8.0.6 total outage: the builder
# wrote a `dns` outbound, deprecated in sing-box 1.11.0 and REMOVED in 1.13.0, and the pinned
# extended core (v1.14.x) rejected every profile's config for carrying one — BLOCKED, kill
# switch, and a 17-node failover replaying the same refusal. The builder must never write it and
# the route must carry the `hijack-dns` rule action the deprecation error itself names.
check(
    "the sing-box config never carries the removed dns outbound",
    'put("type", "dns")' not in files["singBoxBuilder"]
    and 'put("action", "hijack-dns")' in files["singBoxBuilder"]
    and 'DNS_OUT_TAG' not in files["singBoxBuilder"]
    and '"hijack-dns"' in files["singBoxTest"],
)
# MARBLE_SINGBOX_BOOTSTRAP_DOH_V163 — domain egress must not depend on one public DoH literal
# being alive, and the node's own hostname must not ask the Iranian system resolver (which
# answers 10.10.34.35/36). Encrypted IP-literal DoH over DIRECT is first; dns-local last-resort.
check(
    "the node hostname bootstraps via encrypted-direct DNS",
    "DNS_BOOTSTRAP_TAG" in files["singBoxBuilder"]
    and "DNS_LOCAL_TAG" in files["singBoxBuilder"]
    and "isLiteralAddress" in files["singBoxBuilder"]
    and "theProxyHostnameBootstrapsThroughEncryptedDirectDns" in files["singBoxTest"],
)
# MARBLE_ENGINE_SELF_HEAL_V152 — a config rejection is engine-level, and Marble Intelligence
# answers it automatically: the doctor repairs the known removals in place and re-checks, and
# the VPN service latches an engine fault so failover stops replaying it node by node and the
# session rides the other engine instead.
check(
    "the sing-box config doctor exists and is wired into the manager",
    'object SingBoxConfigDoctor' in files["singBoxDoctor"]
    and 'fun repair(' in files["singBoxDoctor"]
    and 'fun isEngineLevelFault(' in files["singBoxDoctor"]
    and 'SingBoxConfigDoctor.hardenForAndroid(' in files["singBox"]
    and 'lastSelfHealNotes' in files["singBox"],
)
check(
    "a local core fault neither changes engines nor penalizes healthy servers",
    'activeEngine = settings.coreEngine()' in files["vpn"]
    and 'allowRecovery = false' in files["vpn"]
    and 'recordProfileFailure = false' in files["vpn"]
    and 'singBoxConfigFaultLatch' not in files["vpn"],
)
check(
    "the self-heal path is pinned by unit tests",
    'theShipped860FaultIsRepairedAutomatically' in files["singBoxSelfHealTest"]
    and 'thePre112DnsAddressKeyIsMigrated' in files["singBoxSelfHealTest"]
    and 'engineLevelFaultsAreRecognisedSoFailoverStopsWalkingNodes' in files["singBoxSelfHealTest"]
    and 'anAlreadyModernConfigComesBackUntouched' in files["singBoxSelfHealTest"],
)
# MARBLE_RESOLVER_POOL_WIDENED_V152 — when an operator disrupts a resolver *set* (the shipped log
# demoted all three original stock endpoints), the intelligence needs candidates on different
# infrastructure to promote, or "demote last, promote first" is a shuffle of dead endpoints.
check(
    "the stock DoH pool carries diverse fallbacks beyond the big three",
    '149.112.112.112' in files["resolverCatalog"]
    and '1.0.0.1' in files["resolverCatalog"]
    and "fun isXrayBootstrapSafe(endpoint: String)" in files["resolverCatalog"]
    and "DnsResolverCatalog.isXrayBootstrapSafe(url)" in files["hardener"]
    and "DnsResolverCatalog.candidates" in files["intel"],
)
# MARBLE_SINGBOX_PROTOCOLS_V153 — the second engine consumes Marble Intelligence's own resolver
# order, not the raw candidate list, so demoted endpoints stay last even when the builder does not
# run effectiveSettings on the live start path.
check(
    "sing-box reads the evidence-ordered resolver pool from Marble Intelligence",
    "fun singBoxResolverPool(" in files["intel"]
    and "singBoxResolverPool(settings)" in files["singBox"],
)
# MARBLE_PING_AIR_V152 — the latency readouts on Servers and Home dropped their tinted fill: on
# a stacked subscription row the slab read as a chip fighting the protocol badge, and the
# glyph/number/unit triad was pressed against its own walls. The measurement stands alone in
# its quality tone now; the width floor survives so numbers still column-align.
# MARBLE_PROTOCOL_IDENTITY — the Home server row dropped its own slab for the shared
# ServerPingStat (MarbleProtocolIdentity.kt): the same tone-only measurement rule now lives in
# one component both lists read, so the invariant is pinned there — the readout must never grow
# a tinted fill back, and the Home row must actually compose it.
# Xray's certificate-pinning keys are read here to *report* the limitation, never written into a
# sing-box config: the fork has no equivalent, and a key it does not know is a config it refuses.
check(
    "the sing-box config never invents an Xray-only schema",
    '.put("pinnedPeerCertSha256"' not in files["singBoxBuilder"]
    and '.put("verifyPeerCertByName"' not in files["singBoxBuilder"]
    and 'pinnedPeerCertSha256' in files["singBoxBuilder"]
    and '"cache_file"' in files["singBoxBuilder"]
    and '"clash_api"' in files["singBoxBuilder"]
    and '"unified_delay"' in files["singBoxBuilder"],
)
# The engine-agnostic reads in the VPN service must name the Xray manager in their else arm; a
# getter that reads itself compiles cleanly and then dies on the stack at connect time.
check(
    "engine-agnostic core reads never recurse",
    "else xray.isAlive" in files["vpn"]
    and "else xray.lastStartPhase" in files["vpn"]
    and "else xray.lastStartError" in files["vpn"]
    and "runCatching { xray.stop() }" in files["vpn"],
)
# Xray's transport telemetry comes from MarbleNG's own Xray patch; reading it on the sing-box
# engine would report another engine's numbers as this one's.
check(
    "Xray transport telemetry is read only on the Xray engine",
    "activeEngine == CoreEngine.XRAY" in files["vpn"],
)

# MARBLE_XRAY_THROUGHPUT_V151 — the two arithmetic bugs behind "connected on Xray but slow".
# Both are operator-precedence / unit errors that compile cleanly and only show up as a slow link.
check(
    "packet loss alone no longer clamps MTU to the minimum",
    "input.tcpStressed && (input.retransmitRate > 0.15 || input.lossRate > 0.15)" in files["mtuPolicy"]
    and "input.tcpStressed && input.retransmitRate > 0.15 || input.lossRate > 0.15" not in files["mtuPolicy"]
    and "packetLossAloneDoesNotClampTheMtu" in files["networkPolicyTest"],
)
check(
    "the recommended MSS is sized for the address family in use",
    "if (input.hasIpv6) 60 else 40" in files["mtuPolicy"]
    and "val overhead = 60" not in files["mtuPolicy"]
    and "recommendedMssFollowsTheAddressFamily" in files["networkPolicyTest"],
)
check(
    "the latency-first queue is sized to the link, not to a constant",
    "LatencyBufferPolicy.tcpBytes(" in files["intel"]
    and "fun tcpBytes(downstreamKbps: Int, rttMs: Double, tunedBytes: Int)" in files["bufferPolicy"]
    and "BASELINE_TCP_BYTES" in files["bufferPolicy"]
    and "aLongFatTunnelGetsEnoughQueueToFillThePipe" in files["bufferPolicyTest"],
)
check(
    "the V151 probe set and the sing-box schema are pinned by unit tests",
    "productMethodsAreExactlyThree" in files["probeMethodTest"]
    and "dnsServersUseTheSchemaSingBoxActuallyReads" in files["singBoxTest"]
    and "theThreeEngineSwitchesReachTheConfig" in files["singBoxTest"],
)
# MARBLE_SINGBOX_PROTOCOLS_V153 — the schema regressions that made translated profiles fail at
# `sing-box check` are blocked at the source and at the doctor: `network` must never be an array,
# Hysteria v1 and v2 must map to their own outbound types, and the throwaway URL-test config must
# run the same check pass as a real start.
check(
    "sing-box never writes an array network field and the doctor repairs one",
    'result.put("network", JSONArray()' not in files["singBoxBuilder"]
    and "migrateNetworkAndTlsFields" in files["singBoxDoctor"]
    and "translatedOutboundsNeverCarryAnArrayNetworkField" in files["singBoxTest"]
    and "anArrayNetworkFieldAndTlsFragmentAreRepaired" in files["singBoxSelfHealTest"],
)
check(
    "Hysteria v1 and v2 translate to their own sing-box outbound types",
    'result.put("type", "hysteria2")' in files["singBoxBuilder"]
    and 'result.put("type", "hysteria")' in files["singBoxBuilder"]
    and "hysteriaV1TranslatesToTheV1OutboundNotHysteria2" in files["singBoxTest"],
)
# MARBLE_SINGBOX_LINK_AUTHORITY_V156 — both the connect path and the measurement path open their
# core through ONE opener that walks every representation of the profile, so the two cannot drift.
# The strictness difference is a parameter of that opener, not a second code path.
check(
    "connect and temporary probes use one tested process/check implementation",
    files["singBox"].count("SingBoxProcessSession.open(") == 1
    and "private fun openFirst(" in files["singBox"]
    and files["singBox"].count("openFirst(") >= 3
    and "candidateBuilds(" in files["singBoxBuilder"]
    and "lastStartStrategy" in files["singBox"]
    and 'listOf("check", "-c",' in files["singBoxSession"]
    and 'connection.responseCode == 200' in files["singBoxSession"]
    and 'singBoxResolverPool(settings)' in files["singBox"]
    and 'intelligence.effectiveSettings(profile, probeSettings)' in files["repo"],
)

# MARBLE_SINGBOX_ANDROID_CLI_CRASH_V157 — an app-UID child of the *Android* sing-box artifact gets
# no netlink interface monitor, and a core built without the upstream nil-guards dereferences one
# in its `direct` outbound: every profile panicked with the same SIGSEGV, and the product reported
# it as "reachable = 0 of 17", as a BLOCKED "Core/configuration error", and — in a Bug Finder scan
# taken while DISCONNECTED — as no failure at all. The fix has four parts and each one is pinned
# here, because every part is the kind of thing a later refactor can silently undo.
check(
    "the Android core is compiled from pinned source, never downloaded as an artifact",
    "scripts/inject-singbox-android-fix.py" in files["native"]
    and "SINGBOX_COMMIT" in files["native"]
    # The injected Go regression tests run on the host before a single ABI is built, and a failure
    # is fatal: a core that panics on Android must never reach jniLibs.
    and "go test \\" in files["native"]
    and "./protocol/direct" in files["native"]
    and 'die "sing-box Android CLI crash regression tests failed"' in files["native"]
    and "build_singbox" in files["native"]
    and not re.search(r"sing-box-[^\s\"']*android", files["native"]),
)
check(
    "the source build never enables the admin panel, whose assets are not in the source tree",
    # The fork's service/admin_panel/service.go embeds `dist`, a Vite bundle it builds with
    # `npm run build` in its own pipeline and gitignores in its own repository. Enabling the
    # tag on a source clone is an instant, unconditional
    # `pattern dist: no matching files found` - which is how every native build on main died
    # after PR #130. MarbleNG is a client and never configures an admin-panel service.
    "with_admin_panel" not in re.search(
        r'^SINGBOX_TAGS="([^"]*)"', files["native"], re.M
    ).group(1).split(",")
    # The graph is resolved for every ABI before a single ABI is compiled, so this class of
    # failure (absent generated asset, unresolvable import) costs seconds, not a full run.
    and "go list \\" in files["native"]
    and "./cmd/sing-box" in files["native"]
    and "sing-box Android package graph does not resolve" in files["native"],
)

check(
    "the crash backport is anchored to the upstream commit and proven in CI",
    "288411b0b9044c11a00a8ab478000e3ec1133101" in files["injector"]
    and "MARBLE_SINGBOX_ANDROID_CLI_CRASH_V157" in files["injector"]
    and "protocol/direct/outbound.go" in files["injector"]
    and "scripts/inject-singbox-android-fix.py" in files["verify"]
    and "go test ./protocol/direct ./route" in files["verify"]
    # The core updater writes main directly, so anchor drift has to kill it *before* it commits a
    # lock nobody can build.
    and "scripts/inject-singbox-android-fix.py" in files["updateCores"],
)

# ── MARBLE_SINGBOX_GO127_FORCE_CLOSE_V161 ────────────────────────────────────────────
# Build run #247 died at "Building sing-box for arm64-v8a": the pinned Xray's go.mod had
# quietly moved the release toolchain from Go 1.26 to Go 1.27, and under Go 1.27 the
# pinned sing-box's v2rayxhttp linknamed a symbol x/net http2 no longer compiles in.
# The fix is a build-time backport with its own injector, and these checks pin every
# piece of it so the failure class cannot come back unnoticed:
#   * the injector is wired into the release build AND the PR gate AND the core updater;
#   * the toolchain-sensitive variant is linked with the same badlinkname tag the release
#     build compiles with, at PR time — the one gate that would have caught run #247
#     before the merge;
#   * the release tag set keeps the tags the force-close (and the fork's own hooks) need.
_release_tags = (
    re.search(r'^SINGBOX_TAGS="([^"]*)"', files["native"], re.M) or re.search(r"$^", "")
).group(1).split(",")
check(
    "the Go 1.27 force-close backport is anchored to the failed run and proven in CI",
    "MARBLE_SINGBOX_GO127_FORCE_CLOSE_V161" in files["injectorGo127"]
    and "transport/v2rayxhttp/dialer.go" in files["injectorGo127"]
    # the exact link error of run #247, recorded so a future reader can diff cause and fix
    and "golang.org/x/net/http2.(*Transport).connPool" in files["injectorGo127"]
    and "force_close_go127.go" in files["injectorGo127"]
    and "force_close_go127_stub.go" in files["injectorGo127"]
    and "force_close_legacy.go" in files["injectorGo127"]
    and "scripts/inject-singbox-go127-fix.py" in files["native"]
    and "scripts/inject-singbox-go127-fix.py" in files["verify"]
    and "scripts/inject-singbox-go127-fix.py" in files["updateCores"]
    and "go-version-file" in files["verify"],
)
check(
    "the sing-box force-close link pin runs with the release build's badlinkname tag",
    "-tags badlinkname" in files["native"]
    and "-tags badlinkname" in files["verify"]
    and "badlinkname" in _release_tags
    and "tfogo_checklinkname0" in _release_tags
    and "MARBLE_SINGBOX_GO127_FORCE_CLOSE_V161" in files["go127Doc"],
)
# MARBLE_TOOLCHAIN_AUTOPILOT_V211 — the staging convention is retired: the branch token writes
# `.github/workflows/*` directly, so a copy of a workflow anywhere else is a version that drifts.
# What the staged copies used to carry is asserted here, against the live files.
check(
    "the workflow staging convention is retired and its fixes live in the workflows themselves",
    not (ROOT / "docs" / "workflows-pending").exists()
    and "scripts/inject-singbox-go127-fix.py" in files["verify"]
    and "go-version-file" in files["verify"]
    and "scripts/inject-singbox-android-fix.py" in files["updateCores"]
    and "scripts/inject-singbox-go127-fix.py" in files["updateCores"],
)
check(
    "V211 the build reads one version file and updates itself to the newest pre-release",
    # One file names every version: the plugin half in pluginManagement, the library half in the
    # module, the distribution in the wrapper.
    "gradle/toolchain.properties" in files["settingsGradle"]
    and 'id("com.android.application") version pin("agp"' in files["settingsGradle"]
    and 'pin("kotlin"' in files["settingsGradle"]
    and "toolchainVersion(" in files["gradle"]
    and 'toolchainVersion("composeBom"' in files["gradle"]
    and 'toolchainVersion("kotlin"' not in files["settingsGradle"]
    and "gradle/toolchain.properties" in files["gradlewScript"]
    # Nothing else names one: a second copy is a version that drifts.
    and "9.9.0-milestone-2" not in files["settingsGradle"]
    and "9.2.1" not in files["rootGradle"]
    and "2.3.10" not in files["rootGradle"]
    and 'V=9.5.1' not in files["gradlewScript"]
    # The autopilot: resolve, prove the app compiles, then push. It is the only writer.
    and "python3 scripts/resolve-toolchain.py --write" in files["updateToolchain"]
    and ":app:compileDebugKotlin" in files["updateToolchain"]
    and "if: steps.moved.outputs.moved == 'yes' && success()" in files["updateToolchain"]
    and "git push origin HEAD:main" in files["updateToolchain"]
    and "MARBLE_TOOLCHAIN_AUTOPILOT" in files["resolveToolchain"]
    # And every workflow takes Gradle from that file rather than from a literal.
    and 'gradle-version: ${{ steps.toolchain.outputs.gradle }}' in files["verify"]
    and 'gradle-version: ${{ steps.toolchain.outputs.gradle }}' in files["build"],
)

_core_lock = json.loads(files["coreLock"])
check(
    "core-lock pins the sing-box source commit and the local patch level",
    len(_core_lock["singbox"].get("commit", "")) == 40
    and bool(_core_lock["singbox"].get("patch", ""))
    # Exactly one digest, and it is the host artifact the Go tests run against. An android/* digest
    # here would mean a prebuilt Android binary is still being fetched — the thing that shipped the
    # crash in the first place, and the reason the build now compiles every ABI from source.
    and len(_core_lock["singbox"].get("sha256", {})) == 1
    and all("-linux-amd64" in key for key in _core_lock["singbox"]["sha256"])
    and not any("android" in key for key in _core_lock["singbox"]["sha256"])
    and "resolve_singbox_commit" in files["coreUpdater"],
)
# MARBLE_TUN2SOCKS_CORE_V222 — the second datapath is a product surface exactly like the second
# proxy engine: a pin, a packaged library, a persisted choice, a start path, a stop path, and a
# page that offers its own options. Any one of those missing makes the choice cosmetic.
# MARBLE_TUN2SOCKS_SHUTDOWN_V223 — the disconnect abort. Three rules, and every file that has to
# hold one of them is asserted here, because the Kotlin compiler cannot see the Go library and the
# Go library cannot see the service.
def _without_go_comments(text: str) -> str:
    """The wrapper with `//` comments stripped, so an invariant can forbid *code*, not prose."""
    return "\n".join(line.split("//", 1)[0] for line in text.splitlines())


_t2s_go = _without_go_comments(files["t2sWrapper"])
# The teardown function on its own: "close the transport last" is a statement about this order,
# not about the file (start() closes a half-built transport earlier, on the CreateStack failure).
_t2s_teardown = _t2s_go[_t2s_go.index("func teardown("):]
_t2s_teardown = _t2s_teardown[: _t2s_teardown.index("\n}\n") + 3]

check(
    "V224 the second datapath stops before it lets go, and only ever closes its own dup",
    # The descriptor belongs to the VpnService and is only lent to the wrapper. This check used
    # to forbid `unix.Close(` in the wrapper outright (V223) — and the crash came back anyway,
    # because the close was never in the wrapper: gVisor's Stack.Wait() removes each NIC with
    # closeLinkEndpoint=true, which runs the pinned tun2socks FD.Close() = unix.Close(fd) on the
    # borrowed number, and the service's fdsan-tagged adoptFd close then aborted the process
    # ("fdsan: double-close of file descriptor 148 detected"). Forbidding close *text* in the
    # wrapper cannot see a close inside Wait(); what makes any present or future stack close
    # harmless is that the device is opened on a dup the wrapper owns. So that is what is
    # asserted now: the dup exists, the device is opened on it, the borrowed number is never
    # opened on and never closed, and the only raw close left is of the dup (the fdbased.Open
    # failure path, where neither tun2socks nor gVisor closes anything).
    "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["t2sWrapper"]
    and "unix.F_DUPFD_CLOEXEC" in _t2s_go
    and "fdbased.Open(strconv.Itoa(ownedFd)" in _t2s_go
    and "fdbased.Open(strconv.Itoa(fd)" not in _t2s_go
    and "unix.Close(fd)" not in _t2s_go
    and "unix.Close(ownedFd)" in _t2s_go
    # ... and the datapath is stopped the only way the endpoint allows: the stopfd, then the wait.
    and "func stopLinkEndpoint(" in _t2s_go
    and "dev.Attach(nil)" in _t2s_go
    and "st.Close()" in _t2s_go
    and "st.Wait()" in _t2s_go
    and "transport.Close()" in _t2s_go
    # The fan-in is closed after the stack: closing it first would leave the stack's forwarders
    # blocked on an unbuffered channel nobody drains.
    and _t2s_teardown.index("st.Wait()") < _t2s_teardown.index("transport.Close()")
    # The device close belongs between the wait and the fan-in: Wait() normally already ran it
    # (through the NIC removal), the pinned FD.Close() is closed-flag guarded, so this call is
    # the fallback that keeps the dup from leaking if a future stack stops closing endpoints —
    # and it may only run once every dispatcher has left the number, which is after Wait().
    and _t2s_teardown.index("st.Wait()") < _t2s_teardown.index("dev.Close()") < _t2s_teardown.index("transport.Close()")
    # A reconnect may not open a second stack over one descriptor.
    and "stateStopping" in _t2s_go
    and "codeStopping       = -7" in _t2s_go
    # The join the service needs before it closes anything.
    and "func marble_t2s_stop(" in _t2s_go
    and "marble_t2s_stop" in files["t2sJni"]
    and "nativeStop" in files["t2sJni"]
    and "fun stopAndWait(" in files["t2sBridge"]
    and "nativeStop(waitMs: Int): Int" in files["t2sBridge"]
    and "const val CODE_STOPPING: Int = -7" in files["t2sBridge"]
    and "const val STOP_TIMEOUT_MS: Int = 1_500" in files["t2sBridge"]
    # The error string a JNI thread may be reading is never freed underneath it.
    and "func currentError()" in _t2s_go
    and "errorSlots" in _t2s_go,
)
check(
    "V223 a cleanup stops its own datapath, closes the descriptor once, and reads a forced exit",
    # The decision lives in one testable place ...
    "object TunnelShutdownPolicy" in files["shutdownPolicy"]
    and "fun stopPlan(core: TunnelCore, datapathActive: Boolean): DatapathStop" in files["shutdownPolicy"]
    and "fun mayCloseDescriptor(datapathOwnsFd: Boolean): Boolean" in files["shutdownPolicy"]
    and "const val REASON_SIGNALED: Int = 2" in files["shutdownPolicy"]
    # ... and the service asks it instead of poking both cores. (V274 narrowed the ask to the
    # one window a signal is meaningful in — inside the in-flight guard — so the call passes
    # the guard's own truth instead of the old OR of two flags that outlive the run.)
    and "TunnelShutdownPolicy.stopPlan(core, datapathActive = true)" in files["vpn"]
    and "DatapathStop.QUIT_AND_JOIN" in files["vpn"]
    and "Tun2SocksTunnel.stopAndWait()" in files["vpn"]
    and "runCatching { HevTunnel.quit() }\n        runCatching { Tun2SocksTunnel.quit() }" not in files["vpn"]
    # One owner for the duplicated descriptor: adopted by the worker, released by it on every
    # path out, closed exactly once under a lock, deferred while the datapath still holds it.
    and "adoptDatapathFd(dupFd)" in files["vpn"]
    and "releaseDatapathFd(tunnelCore)" in files["vpn"]
    and "synchronized(hevFdLock)" in files["vpn"]
    and "TunnelShutdownPolicy.mayCloseDescriptor(datapathOwnsFd.get())" in files["vpn"]
    and 'diag.event(\n            "TUN", "fd-close",' in files["vpn"]
    # Stopping a HEV that never ran is what arms its sticky stop bit (and its abort()).
    and "if (hevActive) stopDatapath()" not in files["vpn"]
    # The forced exit is decoded in both reports, and the second datapath is on the timeline.
    and "TunnelShutdownPolicy.forcedExitReading(exit.reason, exit.status)" in files["bug"]
    and "TunnelShutdownPolicy.forcedExitReading(exit.reason, exit.status)" in files["diag"]
    and '"TUN2SOCKS |", "TUNNEL |"' in files["bug"]
    and "problems(tun2socksLog)" in files["bug"]
    # The rules are pinned by a device-free test and written down in a chapter.
    and "class Tun2SocksShutdownV223Test" in files["shutdownTest"]
    and "TUN2SOCKS_SHUTDOWN_V223.md" in files["readme"]
    and "MARBLE_TUN2SOCKS_SHUTDOWN_V223" in files["shutdownDoc"],
)
# MARBLE_FDSAN_DOUBLE_CLOSE_V224 — one TUN device, two numbers, one owner and one close per
# number. The Go half of this rule is asserted in the V224 datapath check above (and again, on
# the staged release source, by scripts/prepare-native.sh); what belongs here is everything
# around it: the HEV bridge applying the same borrowed-descriptor rule before an auto-bumped
# HEV can reopen the class on the default datapath, the policy marker the Kotlin side reads,
# and the test + chapter that keep the reasoning attached to the code.
check(
    "V224 both datapaths borrow the TUN descriptor and close only their own dup",
    "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["hevJni"]
    and "F_DUPFD_CLOEXEC" in files["hevJni"]
    and "hev_socks5_tunnel_main_from_str((const unsigned char*)s,n,owned_fd)" in files["hevJni"]
    and "close(owned_fd)" in files["hevJni"]
    and "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["t2sJni"]
    and "FD_OWNERSHIP_MARKER" in files["shutdownPolicy"]
    and "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["shutdownPolicy"]
    and "fdsan double-close" in files["shutdownPolicy"]
    # The release build re-asserts the dup on the source it actually compiles, so a wrapper
    # regression fails the native build instead of a user's disconnect.
    and "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["native"]
    and "fdbased.Open(strconv.Itoa(ownedFd)" in files["native"]
    and "class FdsanDoubleCloseV224Test" in files["fdsanTest"]
    and "FDSAN_DOUBLE_CLOSE_V224.md" in files["readme"]
    and "MARBLE_FDSAN_DOUBLE_CLOSE_V224" in files["fdsanDoc"],
)
check(
    "a crashed core is classified as a core fault, never as a config refusal",
    "fun isCoreCrash(" in files["androidRuntime"]
    and "fun isUnusableCore(" in files["androidRuntime"]
    and "fun isPackageManagerFault(" in files["androidRuntime"]
    and "if (SingBoxAndroidRuntime.isUnusableCore(reason)) return false" in files["singBox"]
    and "SingBoxAndroidRuntime.isUnusableCore(reason)" in files["singBoxDoctor"]
    and "theReportedCrashIsClassifiedAsACoreFaultByEveryClassifier" in files["coreCrashTest"]
    # The package-manager WARN is printed by every healthy Android core too, so it must stay
    # evidence: counting it as fatal would turn real per-node schema refusals into "broken device".
    and "aPerNodeRefusalCarryingThePackageManagerWarningStaysPerNode" in files["coreCrashTest"],
)
check(
    "the manager asks the binary whether it can start before it asks any server",
    "fun selfTest(" in files["singBox"]
    and files["singBox"].count("requireUsableCore()") >= 3
    and "SingBoxCoreSelfTest.probe(" in files["singBox"]
    and "fun canaryConfig(" in files["coreSelfTest"]
    and '"direct"' in files["coreSelfTest"]
    and "SingBoxConfigBuilder.DIRECT_TAG" in files["coreSelfTest"]
    # A listening inbound does not prove the box started: outbounds are started after inbounds, so
    # the canary waits out a grace window or it can report PASS microseconds before the panic.
    and "settleMs" in files["singBoxSession"]
    and "private fun settle(" in files["singBoxSession"]
    and "settleMs = SETTLE_MS" in files["coreSelfTest"]
    and "theCoreSelfTestCanaryStartsThePinnedCoreAndServesItsLocalInbound" in files["nativeCoreTest"],
)
check(
    "one local fault stops a sweep instead of becoming seventeen dead servers",
    "probeLocalFaultGate" in files["repo"]
    and "probeLocalFaultGate.isTripped" in files["repo"]
    and "probeLocalFaultGate.trip(result.failureReason, result.success)" in files["repo"]
    and files["repo"].count("probeLocalFaultGate.reset()") == 2
    and files["repo"].count("batchSummary(") >= 3
    and "fun isSweepFatal(" in files["localFaultGate"]
    # What must NOT stop a sweep is half the contract: per-node refusals, capacity, slowness and
    # every network-shaped reason are the sweep's subject matter, not a device fault.
    and '"core-busy:"' in files["localFaultGate"]
    and '"config-unsupported:"' in files["localFaultGate"]
    and "theReasonsThatMustNotStopASweepDoNotStopIt" in files["coreCrashTest"],
)
check(
    "Bug Finder reports an unusable core in every app state",
    "SingBoxAndroidRuntime.isCoreCrash(coreEvidence)" in files["bug"]
    and '"SingBox core start-up"' in files["bug"]
    and "lastProbeFault" in files["bug"]
    and "lastProbeFault = probeLocalFault" in files["repo"],
)
check(
    "the blocked state names the fault's owner without switching engines behind the user's back",
    "faultClass" in files["vpn"]
    and '"Core cannot run on this device"' in files["vpn"]
    and "SingBoxAndroidRuntime.isUnusableCore(coreStartError)" in files["vpn"]
    # Engine selection stays an explicit user contract (MARBLE_SINGBOX_CORE_V151): a broken core
    # is reported, never answered by silently running the other binary.
    and "Explicit engine selection is a contract" in files["vpn"]
    and "activeEngine = CoreEngine." not in files["vpn"],
)

# MARBLE_SINGBOX_PORT_SOVEREIGNTY_V158 — the 09:18–09:26 incident: four `bind: address already in
# use` refusals over eight minutes with alive=false on both engines (an untracked orphan core held
# the port), every refusal walking all three reader candidates, and the blocked state blaming the
# profile. Each half of that sentence is pinned below.
check(
    "the local SOCKS port is attributed and reclaimed before either engine spawns a child",
    "object CorePortGuard" in files["portGuard"]
    # The holder is found through the kernel's own tables: LISTEN inode from /proc/net/tcp{,6},
    # then the socket:[inode] fd link back to a pid. No root, no shell.
    and "fun parseListenerInodes(" in files["portGuard"]
    and "fun findHolderPids(" in files["portGuard"]
    and '"/proc/net/' in files["portGuard"]
    and "socket:[" in files["portGuard"]
    # Ownership is checked twice before any signal: our UID AND our core binary path.
    and "fun isCoreBinary(" in files["portGuard"]
    and "probe.myUid()" in files["portGuard"]
    # Escalation is bounded, TERM first.
    and "SIGTERM" in files["portGuard"]
    and "SIGKILL" in files["portGuard"]
    # The failure vocabulary is the local-fault prefix every classifier already speaks.
    and '"core-port: 127.0.0.1:$port is already in use"' in files["portGuard"]
    # Both engines go through the same guard; neither spawns into a squatted port.
    and "CorePortGuard.reclaim(" in files["singBox"]
    and "CorePortGuard.reclaim(" in files["xray"]
    and "CorePortGuard.androidProbe()" in files["singBox"]
    and "CorePortGuard.androidProbe()" in files["xray"]
    and "CoreEngineInfo.SINGBOX_BINARY" in files["portGuardTest"],
)
check(
    "a bind conflict is a local fault with a named owner, never a config refusal",
    "fun isPortBindConflict(" in files["androidRuntime"]
    and "PORT_REMEDIATION" in files["androidRuntime"]
    and "isPortBindConflict(reason) -> PORT_REMEDIATION" in files["androidRuntime"]
    and "if (SingBoxAndroidRuntime.isPortBindConflict(reason)) return false" in files["singBox"]
    and "if (SingBoxAndroidRuntime.isPortBindConflict(reason)) throw error" in files["singBox"]
    and '"Local port in use"' in files["vpn"]
    # stop() proves its verdict; the evidence outlives the session.
    and "internal fun stop(child: Process): Boolean" in files["singBoxSession"]
    and "lastStopEvidence" in files["singBox"],
)
check(
    "local-client SOCKS handshake aborts are benign evidence, not scan failures",
    "internal object CoreLogNoise" in files["bug"]
    and "CoreLogNoise.isLocalClientHandshakeAbort(line)" in files["bug"]
    and "localClientHandshakeAborts=" in files["bug"]
    and "theReportedClientAbortLinesAreClassifiedBenign" in files["portGuardTest"]
    and "realFaultsAreNeverClassifiedAsClientAborts" in files["portGuardTest"]
    and "theReportedBindConflictLinesOfClassificationAndWalkExclusion" not in files["portGuardTest"]
    and "aStaleCoreHoldingThePortIsReapedAndTheStartProceeds" in files["portGuardTest"]
    and "aForeignHolderIsNamedButNeverSignalled" in files["portGuardTest"],
)
check(
    "MarbleNG's own SOCKS5 requests are RFC 1928 well-formed and delivered in one write",
    # The V158 audit disproved the "MarbleNG can't produce read-fqdn EOFs" claim: socksTarget
    # shipped the domain name without the RFC 1928 length prefix and every request left as
    # three separate writes. The wire shape and the single-write delivery are pinned.
    "internal fun socksTarget(" in files["socksClient"]
    and "return 3 to byteArrayOf(hostBytes.size.toByte()) + hostBytes" in files["socksClient"]
    and "internal fun buildSocks5Request(" in files["socksClient"]
    and "internal fun writeSocks5Request(" in files["socksClient"]
    and "output.write(byteArrayOf(5, 1, 0, target.first.toByte()))" not in files["socksClient"]
    and "aDomainTargetCarriesTheRfc1928LengthPrefix" in files["portGuardTest"]
    and "theDomainRequestLeavesAsOneWellFormedSegment" in files["portGuardTest"]
    and "theRequestIsSentInExactlyOneWrite" in files["portGuardTest"],
)


# MARBLE_SINGBOX_STARTUP_GATE_V162 — the reported session: `core-start-timeout` after 12119 ms,
# `alive=false`, kill switch held, and a retained core log whose entire content was the benign
# Android package-list WARN. Two defects, both reproducible without a device: the readiness
# condition waited for the Clash controller, which this core binds in its LAST start-up stage, so
# a delay that carried no traffic was paid as a failed connect; and `sing-box check` shared the
# child's start-up budget, so a slow validation could leave it a fraction of its window.
check(
    "the local inbound is the readiness gate of a live connect; the controller is a phase",
    "data class StartReadiness(" in files["singBoxSession"]
    # Three phases, named, so a report can say which half of the wait ran out.
    and "interface ReadinessProbes" in files["singBoxSession"]
    and "requireController: Boolean = awaitApi" in files["singBoxSession"]
    and "controllerTimeoutMs: Long = CONTROLLER_TIMEOUT_MS" in files["singBoxSession"]
    and "const val CONTROLLER_TIMEOUT_MS: Long = 2_500L" in files["singBoxSession"]
    and "the local inbound never answered in " in files["singBoxSession"]
    and "the controller never answered in " in files["singBoxSession"]
    # The live connect is the caller that may carry traffic without a controller.
    and "requireController = false" in files["singBox"]
    and "settleMs = LIVE_SETTLE_MS" in files["singBox"]
    and "const val LIVE_SETTLE_MS: Long = SingBoxCoreSelfTest.SETTLE_MS" in files["singBox"]
    and "lastStartReadiness" in files["singBox"]
    # …and the two halves are printed separately, because one sentence for both is what made
    # the reported log unreadable.
    and '"inbound" to (readiness?.inboundUp ?: coreStarted)' in files["vpn"]
    and '"controller" to (readiness?.controllerUp ?: true)' in files["vpn"]
    and "last start-up: inbound=" in files["bug"]
    and "aTunnelWhoseControllerNeverAnswersStillCarriesTraffic" in files["startupGateTest"]
    and "aControllerTheMeasurementActuallyDialsIsStillRequired" in files["startupGateTest"]
    and "anInboundThatNeverOpensIsTheOtherFailureAndSaysWhichOneItWas" in files["startupGateTest"]
    and "aCoreThatDiesAfterItsInboundOpensIsStillReportedAsACrash" in files["startupGateTest"],
)
check(
    "the validation spawn no longer spends the window the child starts in",
    "validateTimeoutMs: Long = VALIDATE_TIMEOUT_MS" in files["singBoxSession"]
    and "const val VALIDATE_TIMEOUT_MS: Long = 8_000L" in files["singBoxSession"]
    and "validator.waitFor(validateTimeoutMs, TimeUnit.MILLISECONDS)" in files["singBoxSession"]
    # Both halves of the fix, not one: the validator may no longer be cut short by the child's
    # clock, and the child's clock may no longer start before the validator has finished.
    and "val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(startupTimeoutMs)" in files["singBoxSession"]
    and "check(left() > 0) { \"core-start-timeout\" }" in files["singBoxSession"]
    and "aSlowValidationNoLongerShrinksTheWindowTheChildStartsIn" in files["startupGateTest"]
    and "aChildThatNeedsLongerThanTheLeftoversStillStarts" in files["startupGateTest"],
)
check(
    "an exhausted start-up window is explained as an exhausted start-up window",
    # The benign package-list WARN rides above every Android failure, so a device that merely
    # timed out was handed the pre-V157 "update MarbleNG / switch to Xray" paragraph.
    "fun isStartupTimeout(" in files["androidRuntime"]
    and "const val STARTUP_TIMEOUT_REMEDIATION: String =" in files["androidRuntime"]
    and "isStartupTimeout(reason) -> STARTUP_TIMEOUT_REMEDIATION" in files["androidRuntime"]
    and "SingBoxAndroidRuntime.STARTUP_TIMEOUT_REMEDIATION" in files["localFaultGate"]
    and "isStartupTimeout(reason) -> STARTUP_TIMEOUT_REMEDIATION" in files["androidRuntime"]
    and "aStartUpTimeoutIsNoLongerExplainedAsThePackageManagerWarning" in files["startupGateTest"]
    and "theTwoHalvesOfTheWaitAreStillNotVerdictsAboutAServer" in files["startupGateTest"]
    and "MARBLE_SINGBOX_STARTUP_GATE_V162" in files["startupGateDoc"],
)

# MARBLE_HOME_IP_STRIP_V151 — the "Show complete IP information" caption is gone from Home. The
# words survive as the glyph's content description, so the strip is still readable out loud.
# MARBLE_MODULAR_CUSTOMIZER_V151 — Home style 4 offers Home style 2's floating control, and its
# Customize affordance can be hidden with the way back kept in Settings.
check(
    "Quick Tile reconnects exact last profile",
    "lastProfile()" in files["tile"]
    and "ACTION_CONNECT_LAST" in files["tile"]
    and "lastProfileSourceId" in files["store"],
)
check(
    "Quick Tile service is permission protected",
    "android.permission.BIND_QUICK_SETTINGS_TILE" in files["manifest"]
    and ".quicktile.MarbleQuickTileService" in files["manifest"],
)

# CI/release.
check("signed build checks out complete history", "fetch-depth: 0" in files["build"])
check("verify invokes central integrity audit", "scripts/system-integrity-check.py" in files["verify"])
check("signed build invokes central integrity audit", "scripts/system-integrity-check.py" in files["build"])
check(
    "native release assets bypass rate-limited metadata API",
    "api.github.com/repos/XTLS/Xray-core/releases/tags" not in files["native"]
    and "releases/download/${XRAY_TAG}/${XRAY_ASSET_NAME}" in files["native"],
)
build_go_cache = cache_dependency_paths(files["build"])
check(
    "Xray Go cache follows the pinned dependency checksum",
    ".bootstrap/xray/go.sum" in build_go_cache,
)
# The second core is compiled from pinned source in the same job, so its module cache has to be
# keyed on its own checksum too — otherwise a fork bump reuses a stale dependency tree and the
# build fails in a way that looks like a network problem.
# MARBLE_TOOLCHAIN_AUTOPILOT_V211 — the second core is compiled from pinned source by
# `scripts/prepare-native.sh`, which clones the fork itself into the bootstrap tree and verifies
# the commit before compiling; the release workflow no longer clones it in a step of its own, so
# the sing-box half of this invariant belongs to the script that does the work.
check(
    "sing-box is built from the pinned source commit, and the cache follows the pinned checksum",
    "singbox-src" in files["native"]
    and ".singbox.commit" in files["native"]
    and "sing-box source is not the pinned commit" in files["native"]
    and ".bootstrap/xray/go.sum" in build_go_cache,
)
check(
    "workflow JavaScript actions use Node 24 generations",
    action_uses_minimum(workflow_sources, "actions/checkout", 7)
    and action_uses_minimum(workflow_sources, "actions/setup-go", 7)
    and action_uses_minimum(workflow_sources, "android-actions/setup-android", 4),
)

# MARBLE_APK_INSTALL_CONTRACT_V195 — "App not installed" the instant Install is tapped is the
# package installer rejecting the native payload, not a slow failure.  Two properties decide it:
# every staged library must be 16 KB ELF aligned (Android 15+ 16 KB-page devices refuse to map,
# and the installer aborts on, 4 KB aligned PT_LOAD segments), and the installer must extract the
# compressed native entries (extractNativeLibs).  The Go cores are not NDK-built, so their
# alignment only exists if CGO_LDFLAGS pins it at every go build; the extraction contract only
# holds if useLegacyPackaging stays true and the merged manifest is normalized, because AGP 9
# forbids android:extractNativeLibs in the source manifest and defaults it to "false" for
# minSdk >= 23.  The cores are also executed from nativeLibraryDir, so a "false" flip is fatal
# both at install time and at runtime.
check(
    "native payload is 16 KB page aligned end to end",
    files["native"].count("max-page-size=16384") >= 5  # 4 go builds + the assertion copy
    and "assert_elf_page_alignment" in files["native"]
    and "APP_SUPPORT_FLEXIBLE_PAGE_SIZES := true" in read("app/src/main/jni/Application.mk")
    and "max-page-size=16384" in read("app/src/main/jni/Android.mk"),
)
check(
    "installer extraction contract is pinned and normalized",
    "useLegacyPackaging = true" in files["gradle"]
    and "marbleNormalizeExtractNativeLibs" in files["gradle"]
    and "android:extractNativeLibs=" in files["gradle"]
    and "MARBLE_APK_INSTALL_CONTRACT_V195" in files["gradle"],
)
check(
    "core binaries ship without AGP stripping",
    '"**/libxray.so"' in files["gradle"]
    and '"**/libmarbleng.so"' in files["gradle"]
    and '"**/libsingbox.so"' in files["gradle"],
)

# MARBLE_RELEASE_INSTALL_GATE_V217 — the install contract was pinned at the source level
# (V195) but never proven on the packaged artifact: apksigner validates that a signature is
# well-formed, not that it is the same identity as the release phones already carry, and
# nothing compared the packaged versionCode/versionName/extractNativeLibs/ABI payload with
# what the release claims to ship. The gate closes all four on every dist APK, plus the
# published-release baseline (strictly newer versionCode, same signing certificate unless
# release-signing.lock pins an intentional rotation), and the Gradle version properties
# fail loudly instead of silently falling back to a downgrade.
check(
    "release APKs prove the install contract before publishing",
    "Verify the APK install contract" in files["build"]
    and "MARBLE_RELEASE_INSTALL_GATE_V217" in files["build"]
    and '"$AAPT2" dump badging' in files["build"]
    and "extractNativeLibs" in files["build"]
    and "useLegacyPackaging=true must keep every lib/* entry DEFLATED" in files["build"]
    and "Signing identity changed" in files["build"]
    and "release-signing.lock" in files["build"]
    and "RELEASE_CERT_SHA256" in files["build"]
    and "not strictly newer" in files["build"],
)
check(
    "release version properties fail loudly instead of a silent downgrade",
    "MARBLE_RELEASE_INSTALL_GATE_V217" in files["gradle"]
    and "Release signing is configured but VERSION_CODE is missing" in files["gradle"]
    and "Release signing is configured but VERSION_NAME is missing" in files["gradle"],
)

build_release = files["build"]

check(
    "release uses a manually selected immutable version",
    "workflow_dispatch:" in build_release
    and "version_name:" in build_release
    and "version_code:" in build_release
    and "bash scripts/release-version.sh" in build_release
    and "gh api --method POST \"repos/$repo/git/refs\"" in build_release
    and "draft:true" in build_release
    and "target_commitish:$target" in build_release
    and "Remote release verification failed: $name" in build_release
    and "Expected exactly five APKs" in build_release
    and "SMART COLLISION-RESOLUTION ALGORITHM" not in build_release
    and "Removing stale unpublished draft" not in build_release,
)

check(
    "successful build never auto-publishes a draft release",
    'gh release edit "$tag" --draft=false' not in build_release
    and "gh release edit $tag --draft=false" not in build_release
    and 'gh release edit "$tag" -p' not in build_release
    and "gh release edit $tag -p" not in build_release
    and "draft:false" not in build_release,
)

# MARBLE_TLS_PINNING_V149 — the "connected but no Internet" root cause must stay fixed.
check(
    "TLS pinning policy is the single authority",
    "object TlsPinningPolicy" in files["tlsPinning"]
    and "verifyPeerCertByName" in files["tlsPinning"]
    and "pinnedPeerCertSha256" in files["tlsPinning"],
)
check(
    "share links read Xray's short pinning keys",
    '"vcn"' in files["tlsPinning"] and '"pcs"' in files["tlsPinning"],
)
check(
    "the parser writes both pinning fields through the policy",
    "TlsPinningPolicy.sanitizeTlsSettings" in files["parser"]
    and "TlsPinningPolicy.VERIFY_BY_NAME_KEYS" in files["parser"]
    and "TlsPinningPolicy.PINNED_SHA256_KEYS" in files["parser"],
)
check(
    "the manual builder writes both pinning fields through the policy",
    "TlsPinningPolicy.sanitizeTlsSettings" in files["manual"]
    and "val verifyPeerCertByName" in files["manual"]
    and "val pinnedPeerCertSha256" in files["manual"],
)
check(
    "the hardener repairs stored profiles before the core sees them",
    "TlsPinningPolicy.sanitizeConfigDocument(src)" in files["hardener"]
    and "fun hardenForDelayTest(" in files["hardener"]
    and "String = harden(source, socksPort, settings, link, underlayHasIpv6)" in files["hardener"]
    and "JSONObject(harden(source, 19091, settings, underlayHasIpv6 = underlayHasIpv6))"
        in files["hardener"],
)
check(
    # Xray v26 removed allowInsecure: emitting it makes TLSConfig.Build() reject the WHOLE config.
    "allowInsecure is never emitted into an Xray config",
    'put("allowInsecure"' not in files["parser"]
    and 'put("allowInsecure"' not in files["manual"]
    and 'put("allowInsecure"' not in files["hardener"],
)
check(
    "fingerprints are emitted as hex, which is what Xray parses",
    "hex.DecodeString" in files["tlsPinning"] or "lowercase hex" in files["tlsPinning"],
)

# MARBLE_PING_TRUTH_V149 — the four product ping methods must not convict healthy servers.
check(
    # `-q` hides the per-packet `time=` lines the RTT parser depends on, so every ICMP ping
    # returned "no-responses" even at 0% packet loss.
    "ICMP never re-acquires ping's quiet flag",
    'add("-q")' not in files["probe"],
)
# The rationale comment in MultiVectorReachability deliberately NAMES the JSSE calls it removed,
# so this invariant is asserted against imports and executable statements, not prose.
_reachability_code = "\n".join(
    line for line in files["reachability"].splitlines()
    if not line.lstrip().startswith(("*", "//", "/*"))
)
check(
    "the Layer-0 gate no longer asks the device CA store about a proxy certificate",
    "javax.net.ssl" not in files["reachability"]
    and "SSLSocketFactory" not in _reachability_code
    and "startHandshake()" not in _reachability_code
    and "endpointIdentificationAlgorithm" not in _reachability_code
    and "internal fun clientHello" in files["reachability"]
    and "internal fun isTlsRecord" in files["reachability"],
)
check(
    "HTTP methods accept any complete status line as a round trip",
    "probe.status > 0" in files["probe"] and "responseCode > 0" in files["probe"],
)
check(
    "HEAD never waits for a body a HEAD response cannot have",
    'httpMethod.equals("HEAD", ignoreCase = true)' in files["probe"],
)
check(
    "ping success rates use the attempts actually made",
    "val denominator = attempts" in files["probe"],
)
check(
    "V149 regressions are pinned by unit tests",
    "TlsPinningPolicyTest" in files["pinningTest"]
    and "PingMethodTruthV149Test" in files["pingTruthTest"],
)

# MARBLE_FREEDOM_SOCKOPT_STRATEGY_V163 — the pinned Xray core reads a freedom hop's resolve
# strategy from `streamSettings.sockopt.domainStrategy` only; the `settings.domainStrategy` /
# `targetStrategy` alias is migrated with a start-up WARNING today and removed tomorrow. The
# hardener must therefore never write the alias and must migrate an imported one.
check(
    "freedom hops carry their resolve strategy in sockopt only, never the deprecated alias",
    "internal fun writeFreedomResolveStrategy(outbound: JSONObject, strategy: String)" in files["hardener"]
    and 'settingsObject.put("targetStrategy"' not in files["hardener"]
    and 'Deprecated freedom.domainStrategy alias written next to sockopt.domainStrategy' in files["hardener"]
    and "MARBLE_FREEDOM_SOCKOPT_STRATEGY_V163" in files["hardener"]
    and "MARBLE_FREEDOM_SOCKOPT_STRATEGY_V163" in files["sinkholeTest"],
)

# MARBLE_RESOLVER_SINKHOLE_V163 — a domestic anti-sanction resolver (dns.shecan.ir …) and an
# endpoint measured with an expired certificate are *excluded* from every emitted resolver graph,
# not merely demoted; the sing-box remote fallback races when the evidence says a peer is failing.
check(
    "domestic and cert-broken resolvers are excluded from both engines' resolver graphs",
    "fun isDomesticResolver(endpoint: String): Boolean" in files["resolverPolicy"]
    and "fun excluded(" in files["resolverPolicy"]
    and "fun withoutExcluded(" in files["resolverPolicy"]
    and "const val CERT_BROKEN_TTL_MS" in files["resolverPolicy"]
    and "val measuredDnsExcludedEndpoints: String" in files["models"]
    and "measuredDnsExcludedEndpoints = dnsExcluded.joinToString" in files["intel"]
    and "ResolverEvidencePolicy.withoutExcluded(candidates, evidence, nowMs)" in files["intel"]
    and "settings.measuredDnsExcludedEndpoints" in files["hardener"]
    and "ResolverEvidencePolicy.isDomesticResolver(url)" in files["hardener"]
    and "ResolverEvidencePolicy.isDomesticResolver(url)" in files["singBoxBuilder"]
    and 'settings.measuredSingBoxDnsParallel) "parallel" else "sequential"' in files["singBoxBuilder"]
    and "MARBLE_RESOLVER_SINKHOLE_V163" in files["sinkholeDoc"]
    and "class ResolverSinkholeV163Test" in files["sinkholeTest"],
)

# MARBLE_SINGBOX_PINNED_PEER_V163 / MARBLE_SINGBOX_PINNED_COMPAT_V164 — a pcs/vcn
# (pinnedPeerCertSha256 / verifyPeerCertByName) profile was originally refused for sing-box
# extended before the fork's parser could accept the link and drop the pin (V163). Now (V164)
# pinned configs are allowed through the translated path with `tls.insecure: true`, and the
# parser candidate is excluded for pinned configs since it silently ignores pcs/vcn.
check(
    "a certificate-pinning profile is translated with insecure for sing-box, not silently dropped",
    "fun pinnedPeerRefusal(profile: ProxyProfile): String?" in files["singBoxBuilder"]
    and "internal fun linkCarriesPin(link: String): Boolean" in files["singBoxBuilder"]
    and "MARBLE_SINGBOX_PINNED_COMPAT_V164" in files["singBoxBuilder"]
    and "if (isPinned || xhttpLink || realityLink) null" in files["singBoxBuilder"]
    and "tls-pinning" in files["singBoxTransport"]
    and "if (engine == CoreEngine.SINGBOX) return SingBoxConfigBuilder.pinnedPeerRefusal(profile)" in files["vpn"]
    and "MARBLE_SINGBOX_PINNED_PEER_V163" in files["pinnedPeerDoc"]
    and "MARBLE_SINGBOX_PINNED_PEER_V163" in files["sinkholeTest"],
)

# MARBLE_REMEMBERED_PING_KEEP_V163 / MARBLE_SETTINGS_HUB_TRIM_V163 — the benchmark table is no
# longer trimmed by a TRIM_MEMORY callback (which then got persisted over the remembered pings),
# and the Settings hub shows a bare title with no version stamp on the Tunnel core row.
# The hub header, as V210 draws it: the title, the tree's own state and the expand/collapse
# action. Scoping the invariant to the header (rather than to the whole 19k-line UI file) is what
# lets it keep saying something exact: the hub's title is one bare word with no version stamp
# under it, whatever else the page grows.

# MARBLE_SINGBOX_ANDROID_CLI_CRASH_V157 — Kotlin block comments NEST, so a KDoc that merely
# *mentions* `/*` never terminates: its own `*/` closes the inner level and the comment swallows
# the rest of the file. kotlinc then answers with one "Unclosed comment" line and a wall of
# "Unresolved reference" errors pointing at files that are perfectly correct — which is exactly
# what this branch's first CI run produced, from `android/*` written as prose in two KDoc lines of
# SingBoxAndroidRuntime.kt. The gradle step is the most expensive place in the workflow to discover
# a tokenizing mistake, and it is also the least informative one, so the tokenizer runs here first.
#
# It is the same tokenizer a developer runs by hand, loaded from tools/kotlin-structure-check.py
# rather than reimplemented: two scanners would eventually become two opinions about what a
# comment is, which is how the mistake got past the local check in the first place.
_structure_spec = importlib.util.spec_from_file_location(
    "kotlin_structure_check", ROOT / "tools" / "kotlin-structure-check.py"
)
kotlin_structure = importlib.util.module_from_spec(_structure_spec)
_structure_spec.loader.exec_module(kotlin_structure)

kotlin_scan = [
    f"{path.relative_to(ROOT)}: {problem}"
    for path in sorted((ROOT / "app" / "src").rglob("*.kt"))
    for problem in kotlin_structure.check(path)
]
check(
    "every Kotlin source tokenizes cleanly — comments nest and terminate, literals close, "
    "braces balance"
    + (f" [first: {kotlin_scan[0]} • {len(kotlin_scan)} problem(s)]" if kotlin_scan else ""),
    not kotlin_scan,
)

# Global concurrency smells.
# ══════════════════════════════════════════════════════════════════════════════
# MARBLE_CORE_CONFIG_SUPERSET_V165 — one authority decides whether a config is
# usable, and it agrees with the pinned core instead of with a copy of it.
#
# The reported outage was three independent vetoes over one fact: a VLESS node
# without TLS. The VPN preflight refused it (a hand-written copy of Xray's rule
# plus a shorter private-address list), the rank gate hid it as
# "censorship-unsafe", and the core itself was refusing it for the reason the
# first two were imitating. All three are now the same code, and the core's rule
# is delegated to the application by one patched function — which is only
# acceptable because the app asks for the same consent the patch waives.
# ══════════════════════════════════════════════════════════════════════════════
check(
    "plaintext consent is one name, shared by the manager, the patch and the docs",
    'const val PLAINTEXT_POLICY_ENV = "MARBLE_ALLOW_UNENCRYPTED_PUBLIC_OUTBOUND"' in files["configSuperset"]
    and "environment()[CoreConfigSuperset.PLAINTEXT_POLICY_ENV] = \"1\"" in files["xray"]
    and 'marblePlaintextOutboundEnv = "MARBLE_ALLOW_UNENCRYPTED_PUBLIC_OUTBOUND"' in files["supersetPolicy"]
    and "MARBLE_ALLOW_UNENCRYPTED_PUBLIC_OUTBOUND" in files["supersetDoc"],
)

check(
    "the core patch is one early return, in the function that owns the rule",
    "func requiresTransportSecurity(address *Address) bool {" in files["supersetInjector"]
    and "marbleAllowsUnencryptedOutbound() {" in files["supersetInjector"]
    and "func marbleAllowsUnencryptedOutbound() bool" in files["supersetPolicy"]
    and "PrintRemovedFeatureError" not in files["supersetPolicy"]
    and "GetPrivateIPMatcher" not in files["supersetPolicy"],
)

check(
    "the pinned-source CI smoke proves the patch and runs its Go tests",
    'python3 "$ROOT/scripts/inject-xray-config-superset.py" "$XRAY_SRC"' in files["native"]
    and "marble_outbound_policy_test.go" in files["native"]
    and "MarbleNG plaintext-outbound consent hook missing from infra/conf/xray.go" in files["native"]
    and files["verify"].count("inject-xray-config-superset.py") >= 1
    and "go test -run 'TestMarble' ./infra/conf" in files["verify"]
    and "TestMarblePlaintextOutboundConsentOverridesPublicAddress" in files["supersetPolicyTest"]
    and "TestMarblePlaintextOutboundConsentParsing" in files["supersetPolicyTest"],
)

check(
    "no app-level VLESS veto survives: preflight, rank and connect ask one authority",
    "private fun isPrivateEndpointHost(" not in files["vpn"]
    and "fun verdict(profile: ProxyProfile, engine: CoreEngine, settings: AppSettings): Verdict"
    in files["configSuperset"]
    and "CoreConfigSuperset.verdict(profile, engine, settings)" in files["vpn"]
    and "CoreConfigSuperset.verdict(profile, engine, settings)" in files["preflight"]
    and "CoreConfigSuperset.verdict(profile, engine, settings)" in files["auditor"]
    and 'if (security == "none"' not in files["vpn"]
    and "verdict.runnable" in files["preflight"]
    and "verdict.note.isNotEmpty()" in files["auditor"],
)



check(
    "the config repair pass is lossless and runs before every consumer of a config",
    'internal const val REMOVED_CHAIN_FIELD = "proxySettings"' in files["configRepairs"]
    and "fun apply(source: String): Report" in files["configRepairs"]
    and "return Report(source, emptyList())" in files["configRepairs"]
    and files["hardener"].count("XrayConfigRepairs.apply(") >= 2
    and "val root = JSONObject(harden(source, 19091, settings, underlayHasIpv6 = underlayHasIpv6))"
        in files["hardener"]
    and "String = harden(source, socksPort, settings, link, underlayHasIpv6)" in files["hardener"]
    and "sockopt.put(\"dialerProxy\", segments[index - 1].primaryTag)" in files["hardener"]
    and '.put(\n                "proxySettings",\n' not in files["hardener"]
    and "transportLayer\", true)" not in files["hardener"]
    and "NativeSingBoxConfig.isNative(root)) return Report(source, emptyList())" in files["configRepairs"],
)

check(
    "Marble never manufactures transport security for a node that did not ask for it",
    'put("security", "tls")' not in files["configRepairs"]
    and 'put("security", "reality")' not in files["configRepairs"]
    and "security-inferred-from-" in files["configRepairs"]
    and "repairs.isEmpty()) return Report(source, emptyList())" in files["configRepairs"],
)

check(
    "share links are read by one alias-aware, Uri-free reader",
    "private fun params(uri: Uri): ShareLinkParams" in files["parser"]
    and files["parser"].count("getQueryParameter(") == 0
    and "fun ofRawLink(raw: String): ShareLinkParams" in files["linkParams"]
    and "fun first(vararg keys: String, default: String = \"\")" in files["linkParams"]
    and "XHTTP_LINK_FIELDS" in files["parser"]
    and '"serviceName", "service"' in files["parser"]
    and "mlkem768x25519plus" in files["parser"],
)

check(
    "rendered IPv6 XHTTP REALITY links keep their wire fields on both engines and both ping paths",
    "ShareLinkNormalizer.normalize(match.value)" in files["parser"]
    and "ShareLinkNormalizer.normalize(raw)" in files["singBoxBuilder"]
    and "ShareLinkNormalizer.normalize(raw)" in files["linkParams"]
    and "XhttpExtra.parse(it)" in files["parser"]
    and "XhttpExtra.parse(raw)" in files["singBoxTransport"]
    and "if (isPinned || xhttpLink || realityLink) null" in files["singBoxBuilder"]
    and "xhttpLink -> listOfNotNull(fromLink, stored)" in files["singBoxBuilder"]
    and "LinkWireParity.matches(profile, derived)" in files["repo"]
    and "AddressFamilyPolicy.excludedIpv6Endpoint(profile.host, settings)" in files["vpn"]
    and 'failureReason = "ipv6-disabled"' in files["probe"]
    and "!AddressFamilyPolicy.isLiteralIp(host)" in files["probe"]
    and "class VlessXhttpRealityIpv6Test" in files["vlessIpv6Test"]
    and "base64ExtraAndTopLevelTuningArePreservedNotSilentlyOverwritten" in files["vlessIpv6Test"]
    and "IPv6-only endpoint" in files["vlessIpv6Doc"],
)

# MARBLE_REALITY_MLKEM_HANDSHAKE_V194 — a VLESS/REALITY node that connects in v2rayNG failed
# 55/55 here with `reality verification failed`, deterministically, on every destination. The
# keys were innocent (they travel verbatim; no base64 decode of `pbk` exists on that path): the
# fault is the handshake shape. Xray >= v26.9.8 REALITY servers require the X25519MLKEM768 key
# share, which the pinned sing-box core strips unless its reality block sets
# `support_x25519mlkem768` — and neither its link parser nor MarbleNG's translator used to set
# it. The translator now emits the flag (safe for older servers, which scan X25519 first and
# tolerate the extra share), REALITY links skip the core parser that cannot emit it, and the
# residual rejections are classified with the actual remedy instead of being retried blindly.
check(
    "translated REALITY carries the hybrid key share current servers require, and REALITY links skip the core parser that cannot emit it",
    '.put("support_x25519mlkem768", true)' in files["singBoxTransport"]
    and "internal fun linkCarriesReality(link: String): Boolean" in files["singBoxBuilder"]
    and "if (isPinned || xhttpLink || realityLink) null" in files["singBoxBuilder"]
    and "object RealityHandshakePolicy" in files["realityPolicy"]
    and 'const val SINGBOX_MARKER = "reality verification failed"' in files["realityPolicy"]
    and "RealityHandshakePolicy.check(RealityHandshakePolicy.scan(coreEvidence), active)" in files["bugFinder"]
    and "class RealityMlkemHandshakeTest" in files["realityMlkemTest"]
    and "urlSafeKeyAlphabetSurvivesImportByteIdentical" in files["realityMlkemTest"]
    and "singboxTranslationEmitsMlkemFlagWithVerbatimKeys" in files["realityMlkemTest"]
    and "realityLinksSkipTheCoreParserOnBothTransports" in files["realityMlkemTest"]
    and "X25519MLKEM768" in files["realityMlkemDoc"],
)

check(
    "a repeated config refusal costs one event, and never a skipped reconnect",
    "configBlockGuard.observe(profile.id, issue)" in files["vpn"]
    and "private fun failBeforeTunnel(reason: String, loud: Boolean = true)" in files["vpn"]
    and "const val MAX_QUIET_MS = 600_000L" in files["blockGuard"]
    and "Pure with respect to the caller's control flow" in files["blockGuard"]
    and "class ConfigBlockGuard(\n    private val now: () -> Long" in files["blockGuard"],
)

check(
    "the second core is never judged by the first core's shape rules",
    "engine == CoreEngine.SINGBOX && profile.raw.isNotBlank()" in files["preflight"]
    and "singbox-parser-link" in files["preflight"]
    and '"core-gap"' in files["preflight"]
    and "CORE_GAP_TRANSPORT_REMOVED" in files["configSuperset"]
    and "CORE_GAP_KCP_CAMOUFLAGE" in files["configSuperset"]
    and "CORE_GAP_KCP_CAMOUFLAGE" in files["persianLexicon"],
)

check(
    "V165 behaviour is covered by named tests and a chapter that explains the boundary",
    "class CoreConfigSupersetV165Test" in files["supersetTest"]
    and "class XrayConfigRepairsV165Test" in files["repairsTest"]
    and "class ShareLinkParamsV165Test" in files["linkParamsTest"]
    and "class ConfigBlockGuardV165Test" in files["blockGuardTest"]
    and "MARBLE_CORE_CONFIG_SUPERSET_V165" in files["supersetDoc"]
    and "MARBLE_CORE_CONFIG_SUPERSET_V165" in files["interopDoc"]
    and "requiresTransportSecurity" in files["supersetDoc"]
    and "CoreConfigSuperset" in files["interopDoc"],
)

# MARBLE_HOME_STATUS_REFRAME_V187 — the fourth dock slot is user-owned, and one shared status
# card serves all four Home presentations with a compact route row plus optional live throughput.
# MARBLE_HOME_CLOUD_DEPTH_V191 — the flat-plane era of that card ended: the container is shared
# exactly as before, but it now carries the product depth contract (one cool brand shadow, a
# gradient rim, a whisper wash) instead of V187's total shadow ban. The invariant pins the lift.
check(
    "V167 behaviour is covered by named tests and a chapter",
    "class DockSlotV167Test" in files["dockSlotTest"]
    and "MARBLE_DOCK_SLOT_V167" in files["dockSlotDoc"]
    and "MARBLE_HOME_COMPACT_BANNER_V167" in files["dockSlotDoc"]
    and "dockSlotIndex" in files["dockSlotDoc"]
    and "Fourth tab" in files["dockSlotDoc"],
)
# MARBLE_IP_IDENTITY_V251 — the fourth tab stopped being a shortcut. The check above still holds
# (the doc still says "Fourth tab"); this one pins what it became, and that the three retired
# shortcut ids resolve to it instead of to a page that no longer exists.
check(
    "V251 the fourth tab is the IP page in every state, with no shortcut left behind",
    "IP(\"ip\")" in files["models"]
    and "val DEFAULT: DockSlotKind get() = IP" in files["models"]
    and 'DOCK_SLOT_CAPTION_IP: String = "IP"' in files["models"]
    and "IpIdentityScreen(" in files["marbleApp"]
    and "CustomSlotScreen(" not in files["marbleApp"]
    and "ExitIpDetailsSheet(" not in files["marbleApp"]
    and "fun ExitIpDetailsSheet(" not in files["marbleModals"]
    and not (ROOT / "app/src/main/java/com/marbleng/app/ui/CustomSlotScreen.kt").exists(),
)

# The sweep itself: four planes, none of which needs a live tunnel to answer.
check(
    "V251 a sweep reads the device, the exit, the metadata and a witness per family",
    "fun refreshIpStack(" in files["repo"]
    and "var ipStackReport by mutableStateOf<IpStackReport?>(null)" in files["repo"]
    and "fun captureIpDevicePlane(" in files["repo"]
    and "fun probeIpExit(" in files["repo"]
    and "fun enrichIpEgress(" in files["repo"]
    and "fun probeIpReachability(" in files["repo"]
    and "IpEchoProbe.observe(" in files["repo"]
    and "fun literalOf(body: String, family: IpKind): String?" in files["ipEchoProbe"]
    and "SocksHttpClient.get(" not in files["repo"]
    # The page sweeps on arrival, in every state, instead of waiting for a tunnel or a tap.
    and "repo.refreshIpStack()" in files["ipIdentityScreen"]
    and "report.tunnelActive" in files["ipIdentityScreen"],
)

# The arithmetic is pure and the drawing is only drawing.
check(
    "V251 the address arithmetic is pure, tested on the host, and never resolves a literal",
    "object IpAddressBook" in files["ipAddressBook"]
    and "MARBLE_IP_IDENTITY_V251" in files["ipAddressBook"]
    and "fun scopeOf(address: String): IpScope" in files["ipAddressBook"]
    and "fun parseIpv6(address: String): List<Int>?" in files["ipAddressBook"]
    and "fun isTunnelInterface(name: String): Boolean" in files["ipAddressBook"]
    and "InetAddress.getByName" not in files["ipAddressBook"]
    and "InetAddress.getByName" not in files["ipEchoProbe"]
    and "class IpIdentityV251Test" in files["ipIdentityTest"]
    and "fun aLocalAddressOnTheTunnelIsNotReportedAsThePublicExit()" in files["ipIdentityTest"]
    and "class IpEchoProbeV251Test" in files["ipEchoTest"]
    and "fun aPrivateAnswerFromAPublicServiceIsTreatedAsNoAnswer()" in files["ipEchoTest"],
)

# MARBLE_SOCKET_FLIGHT_V168 — one authority owns the tuning of every socket that crosses the
# physical network. Xray and sing-box used to tune different sockets and forget others, and HEV
# paid an extra handshake round trip per app connection. These invariants keep the two writers,
# the TUN config and the pinned-core-verified option names in lockstep.
check(
    "V168 physical-socket policy exists and is shared by both engines",
    "object CoreSocketPolicy" in files["socketPolicy"]
    and "MARBLE_SOCKET_FLIGHT_V168" in files["socketPolicy"]
    and "fun writeXrayPhysicalTcpSockopt(" in files["socketPolicy"]
    and "fun writeSingBoxPhysicalDial(" in files["socketPolicy"]
    and "CoreSocketPolicy.writeXrayPhysicalTcpSockopt" in files["hardener"]
    and "CoreSocketPolicy.applyDefaultUtlsFingerprint" in files["hardener"]
    and "CoreSocketPolicy.writeSingBoxPhysicalDial" in files["singBoxBuilder"]
    and "class SocketFlightV168Test" in files["socketFlightTest"],
)
check(
    "V168 Xray offers MPTCP and BBR on the socket that actually dials",
    '"tcpMptcp", true' in files["socketPolicy"]
    and '"tcpCongestion", "bbr"' in files["socketPolicy"]
    # The generated terminal fragment dialer is built with the physical-socket profile.
    and "CoreSocketPolicy.writeXrayPhysicalTcpSockopt(" in files["hardener"]
    # tcpKeepAliveCount is not a real Xray sockopt field; it must never be emitted by either writer.
    and "tcpKeepAliveCount" not in files["hardener"]
    and "tcpKeepAliveCount" not in files["socketPolicy"],
)
check(
    "V168 sing-box terminal hops carry the full dial flight, chained hops carry only detour",
    '"tcp_multi_path", true' in files["socketPolicy"]
    and '"udp_fragment", true' in files["socketPolicy"]
    and '"tcp_keep_alive"' in files["socketPolicy"]
    and '"tcp_keep_alive_interval"' in files["socketPolicy"]
    and "fun directOutbound(" in files["singBoxBuilder"]
    # The Android-CLI-banned graphical dial fields must never be reintroduced by this policy.
    and "network_strategy" not in files["socketPolicy"]
    and "network_type" not in files["socketPolicy"]
    and "bind_interface" not in files["socketPolicy"],
)
check(
    "V168 HEV YAML is built purely, with pipelining, a fragment-safe connect budget and a wider UDP pool",
    "object HevTunnelPolicy" in files["hevPolicy"]
    and "pipeline: true" in files["hevPolicy"]
    and "tcp-fastopen" in files["hevPolicy"]
    and "connect-timeout" in files["hevPolicy"]
    and "udp-copy-buffer-nums" in files["hevPolicy"]
    and "HevTunnelPolicy.buildConfig(" in files["vpn"]
    # The inline YAML builder inside the service must be gone: one writer, one test target.
    and 'add("socks5:")' not in files["vpn"],
)
# Google retired the legacy 'tools' SDK package (2026-09) while setup-android@v4 defaults its
# packages input to 'tools platform-tools'; every run then died at 'Set up Android SDK' before
# any repo code was compiled. Every v4 call site in a live workflow must name surviving packages.
def _setup_android_pins_packages(wf: str) -> bool:
    return (
        wf.count("uses: android-actions/setup-android@v4") >= 1
        and wf.count("uses: android-actions/setup-android@v4")
        == wf.count('packages: "platform-tools"')
    )

check(
    "V168 CI: workflows never rely on the retired default 'tools' SDK package",
    _setup_android_pins_packages(workflow("verify.yml"))
    and _setup_android_pins_packages(workflow("build.yml"))
    and all(
        "uses: android-actions/setup-android@v4" in f.read_text(encoding="utf-8")
        for f in [ROOT / ".github/workflows/verify.yml", ROOT / ".github/workflows/build.yml"]
    ),
)
check(
    "V168 behaviour is pinned by named tests and explained by a chapter",
    "class SocketFlightV168Test" in files["socketFlightTest"]
    and "MARBLE_SOCKET_FLIGHT_V168" in files["socketFlightTest"]
    and "MARBLE_SOCKET_FLIGHT_V168" in files["socketFlightDoc"]
    and "pipeline" in files["socketFlightDoc"]
    and "tcp_multi_path" in files["socketFlightDoc"]
    and "udp_fragment" in files["socketFlightDoc"],
)

# MARBLE_RESERVED_TAG_COLLISION_V183 — `existing tag found: block` (exit code 23). The hardener
# appends its own block/direct/dns-out/fragment outbounds, so an imported document that already
# names one of them must be renamed before the graph is read, and a load refusal must be reported
# as a document fault rather than as "Kill switch active".
check(
    "V183 imported outbounds can never collide with the tags the hardener emits",
    "renameReservedImportedTags(old)" in files["hardener"]
    and 'internal val RESERVED_OUTBOUND_TAGS: Set<String> = setOf(' in files["hardener"]
    and '"block", "direct", "dns-out"' in files["hardener"]
    and 'internal fun importedAliasFor(tag: String): String = "import-$tag"' in files["hardener"]
    and "if (tag in byTag) {" in files["hardener"]
    and 'private val infra = setOf("freedom", "direct", "blackhole", "block", "dns", "loopback")' in files["hardener"]
    and "canonicalizeProtocolAlias(outbound, repairs)" in files["configRepairs"]
    and '"direct" to "freedom"' in files["configRepairs"]
    and '"block" to "blackhole"' in files["configRepairs"],
)
check(
    "V183 an Xray load refusal is classified and named in every reader",
    "object XrayStartFailure" in files["xrayStartFailure"]
    and "DUPLICATE_OUTBOUND_TAG" in files["xrayStartFailure"]
    and 'if (!line.contains("ok=false")) return ""' in files["xrayStartFailure"]
    and 'XrayStartFailure.classify(xray.lastStartError, allRuntime)' in files["bug"]
    and '"Xray core start-up"' in files["bug"]
    and '"PROCESS EXIT HISTORY"' in files["bug"]
    and '"ANDROID PROCESS EXIT HISTORY"' not in files["bug"]
    and 'XrayStartFailure.faultClass(coreStartError, "Core/configuration error")' in files["vpn"]
    and "internal fun summarizeStartFailure(lines: List<String>): String" in files["xray"]
    and "class ReservedTagCollisionV183Test" in files["reservedTagTest"]
    and "existing tag found: block" in files["reservedTagTest"]
    and "MARBLE_RESERVED_TAG_COLLISION_V183" in files["reservedTagDoc"],
)

# MARBLE_EXPRESSIVE_MOTION_V186 — the motion chapter is a library, an adoption and a contract.
# The library holds the Material 3 Expressive tokens (emphasized curves, duration ladder,
# stagger step), the physical specs (release/pop/settle springs, entrance and roll pieces) and
# the pure wave math; the product UI must actually run on it — wavy indicators, arrival
# cascades, page depth, rolling readouts and the expressive transitions; the pure math is
# pinned by a named test class; and the chapter document explains the boundary. A design
# chapter that stops being used is drift, and drift is what this checker catches.


# MARBLE_SERVERS_HIERARCHY_V189 — the Servers page is two levels now, and the difference between
# them is the design: a subscription card (largest radius, boldest outline, largest type) and the
# servers nested inside it (smaller in every shared dimension, inset, borderless, hairline
# separated). A pure table owns the sizes and the plan arithmetic, the product reads that table,
# and a named test pins both — a nested row that grows back to the size of its card has to fail
# here before it can ship.

# MARBLE_VISUAL_REPAIR_V190 — the real-device review of Home and Servers.

# ---------------------------------------------------------------------------
# MARBLE_IP_FAMILY_SCAN_V196 / MARBLE_IPV6_FALLBACK_LADDER_V196 / MARBLE_DNS_DOMAIN_FAULT_V196
#
# The reported outage was not a broken network: Force IPv6 refused every IPv4-only server in the
# library before the tunnel existed, and the kill switch held the old TUN each time. These
# invariants pin the shape of the fix — one decision point, one measured fact behind it, and no
# reader left holding the raw preference.
# ---------------------------------------------------------------------------
check(
    "V196 a forced address family degrades along a ladder instead of refusing",
    # The ladder owns all four rungs and the two honest refusals...
    "enum class FamilyRung" in files["familyLadder"]
    and "IPV6_STRICT" in files["familyLadder"]
    and "IPV6_FIRST" in files["familyLadder"]
    and "IPV4_FIRST" in files["familyLadder"]
    and "REFUSED" in files["familyLadder"]
    and "fun resolve(" in files["familyLadder"]
    and "fun apply(" in files["familyLadder"]
    # ...and the strict opt-in is the only thing that can still turn one into a refusal.
    and "strict: Boolean = false" in files["familyLadder"]
    and "val strictAddressFamily: Boolean = false" in files["models"]
    and 'prefs.getBoolean("strictAddressFamily", false)' in files["store"]
    and 'putBoolean("strictAddressFamily", s.strictAddressFamily)' in files["store"],
)
check(
    "V196 the family rung is decided once, where every reader already looks",
    # MarbleIntelligence.effectiveSettings is the single funnel of the connect path, the delay
    # test, the ranking pool and every prober. Deciding anywhere else is how one reader ends up
    # honouring a policy six others do not.
    "val familyResolution = familyResolution(profile, base, n)" in files["intel"]
    and "Ipv6FallbackLadder.apply(" in files["intel"]
    and "fun familyResolution(" in files["intel"]
    and "var ipFamilyEvidence:" in files["intel"]
    and "Ipv6FallbackLadder.apply(settings, resolution)" in files["repo"]
    and "fun familyResolutionFor(" in files["repo"]
    # The preflight that produced `Kill switch active` now asks the ladder first.
    and "repo.familyResolutionFor(profile)" in files["vpn"]
    and "resolution?.refusal?.let" in files["vpn"]
    # ...and the shared predicate no longer excludes anything unless strict was asked for.
    and "if (!settings.strictAddressFamily) return false" in files["addressFamily"],
)
check(
    "V196 a server's address family is measured, not guessed",
    "fun scan(" in files["familyScanner"]
    and "enum class IpFamilyVerdict" in files["familyScanner"]
    # Records and reachability stay separate facts: an AAAA nobody dialled is not IPv6 support.
    and "IPV6_UNPROVEN" in files["familyScanner"]
    and "IPV4_ONLY" in files["familyScanner"]
    and "fun classify(" in files["familyScanner"]
    # Encrypted DoH only — a scan must never leak a node name to the local resolver.
    and "AddressFamilyPolicy.resolveFamilyWithBudget" in files["familyScanner"]
    # A verdict belongs to one physical network and expires.
    and "fun usableOn(" in files["familyScanner"]
    and "const val TTL_MS" in files["familyScanner"]
    # Durable, bounded, and reachable from the repository the UI reads.
    and "fun loadIpFamilyScans(" in files["store"]
    and "fun saveIpFamilyScan(" in files["store"]
    and "fun scanIpFamily(" in files["repo"]
    and "fun scanIpFamilyForProfiles(" in files["repo"],
)
# MARBLE_FAMILY_SCAN_UI_RETIRED_V220 — the scan UI is retired by product decision: no page may
# offer a scan, report a verdict or draw a family chip. The measurement backend (IpFamilyScanner,
# the ladder, the store, the repository entry points) still serves the tunnel and keeps its own
# pins; only the surface is gone.
check(
    "V196 one failing name is not a failing resolver pool",
    "object DnsDomainFaultPolicy" in files["domainFault"]
    and "DISTINCT_ENDPOINTS_FOR_FAULT" in files["domainFault"]
    and "fun isDomainFaultLine(" in files["domainFault"]
    # Domain-faulted lines are filtered out BEFORE endpoint attribution and the storm detector.
    and "DnsDomainFaultPolicy.observe(" in files["intel"]
    and "DnsDomainFaultPolicy.isDomainFaultLine(it, faults, nowMs)" in files["intel"]
    and "ResolverEvidencePolicy.observe(attributable.asSequence(), before, nowMs)" in files["intel"]
    # The storm guard can now be stood down by evidence of recovery, not only by the clock.
    and "fun recordProvenAnswer(" in files["stormGuard"]
    and "stormGuard.recordProvenAnswer(nowMs)" in files["intel"]
    # And the report names the site instead of blaming the pool.
    and "DNS name faults" in files["bugFinder"]
    and "dnsDomainFaultSummary()" in files["bugFinder"],
)
check(
    "V196 the family ladder, the scan and the name classifier are pinned by tests and a chapter",
    "class Ipv6FallbackLadderTest" in files["familyLadderTest"]
    and "forceIpv6OnAnIpv4OnlyNodeDialsIpv4InsteadOfRefusing" in files["familyLadderTest"]
    and "strictEnforcementStillRefusesAndNamesTheAlternative" in files["familyLadderTest"]
    and "class IpFamilyScannerTest" in files["familyScannerTest"]
    and "anAdvertisedIpv6ThatNeverAnswersIsUnprovenNotAbsent" in files["familyScannerTest"]
    and "class DnsDomainFaultPolicyTest" in files["domainFaultTest"]
    and "twoIndependentEndpointsFailingTheSameNameIsADomainFault" in files["domainFaultTest"]
    and "oneEndpointFailingManyNamesStaysEndpointEvidence" in files["domainFaultTest"]
    and "class DnsStormGuardV196Test" in files["stormGuardTest"]
    # The strict contract keeps its own regression file, opting in explicitly.
    and "strictAddressFamily = true" in files["ipv6Test"]
    and "forceIpv6WithoutStrictDegradesInsteadOfRefusing" in files["ipv6Test"]
    and "MARBLE_IP_FAMILY_SCAN_V196" in files["familyScanDoc"]
    and "IP_FAMILY_SCAN_V196.md" in files["readme"],
)

# =================================================================================================
# V197 — the four fixes
# =================================================================================================

check(
    "V197 a family is only called absent when independent resolvers say so",
    # The resolver used to keep the FIRST provider that answered, and the winner was chosen before
    # its answer was parsed: one empty answer section deleted a whole family and a dual-stack
    # server was reported IPv4-only. Both families are now asked in parallel, with witnesses.
    "fun resolveAll(" in files["endpointResolver"]
    and "fun queryFamily(" in files["endpointResolver"]
    and "MIN_WITNESS_PROVIDERS" in files["endpointResolver"]
    and "MAX_WITNESS_PROVIDERS" in files["endpointResolver"]
    and "fun resolveFamilyWithBudget(" in files["addressFamily"]
    # ...and the scan refuses to believe absence from a single silent answer.
    and "fun resolveFamilies(" in files["familyScanner"]
    and "RESOLVE_CONFIRM_PASSES" in files["familyScanner"]
    and "MIN_CONFIRM_BUDGET_MS" in files["familyScanner"],
)
check(
    "V197 a lost first IPv6 packet does not cost a server its IPv6",
    # One connect per address decided reachability, and the first IPv6 packet on a link is exactly
    # the one neighbour discovery and PMTU discovery eat. Bounded retries, still a finite sweep.
    "CONNECT_ATTEMPTS_PER_ADDRESS" in files["familyScanner"]
    and "fun probeAddress(" in files["familyScanner"]
    and "CONNECT_ATTEMPTS_PER_ADDRESS" in files["familyScannerTest"]
    and "aSingleLostIpv6PacketDoesNotBrandADualStackNodeIpv4Only" in files["familyScannerTest"]
    and "aFamilyThatOnlyAppearsOnTheConfirmingResolutionIsBelieved" in files["familyScannerTest"],
)
check(
    "V197 IPv6 is the preferred family inside the noise floor",
    # The user's goal is the fastest path and for Marble that path is IPv6, so a handshake
    # difference too small to be real must not be allowed to argue the tunnel out of it.
    "IPV6_PREFERENCE_TOLERANCE_MS" in files["familyScanner"]
    and "val ipv6Preferred" in files["familyScanner"]
    and "ipv6WinsATieAndEverythingInsideTheNoiseFloor" in files["familyScannerTest"],
)
check(
    "V197 every added server is located, including the ones a label already names",
    # The old sweep skipped any node whose own label named a country, so the flag was the
    # subscription's claim and not the address's fact. The label now orders the queue only.
    "fun ensureServerInsights(" in files["repo"]
    and "ensureServerInsights()" in files["repo"]
    and "LOCATION_SWEEP_CONCURRENCY" in files["repo"]
    and "INSIGHT_FAMILY_BATCH" in files["repo"]
    # A lone answer is remembered as lone, so the next sweep can promote it.
    and "verdict.provisional" in files["repo"]
    and "loadServerLocationProvisional" in files["store"],
)
check(
    "V197 a single uncontradicted geo answer is shown and marked provisional",
    # Two of three providers being unreachable used to mean "no flag", which is the same thing as
    # not having tested. Silence is not disagreement — but a thin answer stays thin until proved.
    "enum class LocationConfidence" in files["locationResolver"]
    and "data class ServerLocationVerdict" in files["locationResolver"]
    and "MIN_SILENT_WITNESSES_FOR_LONE_ACCEPT" in files["locationResolver"]
    and "fun resolveCountryDetailed(" in files["locationResolver"]
    and "val provisional" in files["locationResolver"]
    # The quorum rule that was already right is untouched, and still pinned by its own test.
    and "voteRequiresAnIndependentQuorum" in files["locationTest"]
    and "oneAnswerWhileTheRestOfThePoolIsUnreachableIsAccepted" in files["locationV197Test"]
    and "aLoneAnswerIsMarkedProvisionalSoItIsTestedAgain" in files["locationV197Test"],
)
check(
    "V197 a repeated hide request is contained instead of logged a hundred times",
    "MARBLE_IME_HIDE_COOLDOWN_MS" in files["ime"]
    and "fun hide(): Boolean" in files["ime"]
    and "val suppressedHides" in files["ime"]
    and "class MarbleImeHiderTest" in files["imeTest"]
    and "aLoopInsideTheCooldownCostsOneCallInsteadOfAHundred" in files["imeTest"],
)
check(
    "V197 the route probe is multi-target from the first sample, and a pivot is a race",
    # A cycle that follows a failed one used to re-measure the same silent target and only then
    # ask somebody else, one at a time. Now it races two targets, and a pivot races its candidates.
    "fun raceFirstSample(" in files["vpn"]
    and "fun routeProbePartnerFor(" in files["vpn"]
    and "lastRouteCycleVerified" in files["vpn"]
    and "PIVOT_RACE_TARGETS" in files["vpn"]
    # A freshly cleared window is not worth scoring yet: latency publishes, the score waits.
    and "PIVOT_QUALITY_MIN_SAMPLES" in files["vpn"]
    and "holdQuality" in files["vpn"]
    and "holdQuality: Boolean = false" in files["repo"]
    and "score settling after target change" in files["repo"],
)
check(
    "V197 the four chapters are pinned by tests and written down",
    "MARBLE_IP_FAMILY_TRUTH_V197" in files["familyScanner"]
    and "MARBLE_SERVER_LOCATION_V197" in files["locationResolver"]
    and "MARBLE_IME_HYGIENE_V197" in files["ime"]
    and "MARBLE_ROUTE_PROBE_MULTI_TARGET_V197" in files["vpn"]
    and "IPV6_TRUTH_LOCATION_AND_IME_V197.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_HIGH_JITTER_SHIELD_V206 / V207
# ---------------------------------------------------------------------------
# Very high jitter was handled by a mean that one packet destroys, a verdict that is a single
# bit, thresholds that ignore what is normal for the link in front of us, and a response whose
# cost grew with the severity. The shield replaces all four.
check(
    "V206 the high-jitter shield measures dispersion robustly and relative to the link",
    "object HighJitterShield" in files["highJitterShield"]
    # Robust dispersion: the IQR, not the mean (one packet moves it) and not the MAD (which is
    # exactly zero on a link that alternates between two paths — defect E of the first cut).
    and "IQR_TO_SIGMA" in files["highJitterShield"]
    and "fun robustJitterMs()" in files["highJitterShield"]
    and "SPIKE_IQR_FACTOR" in files["highJitterShield"]
    # Relative to the link's own baseline, with an absolute floor for a link never seen calm.
    and "BASELINE_SEED_MAX_MS" in files["highJitterShield"]
    and "ABSOLUTE_CALM_MS" in files["highJitterShield"]
    and "BASELINE_HEADROOM" in files["highJitterShield"],
)
check(
    "V207 the shield's statistics are lazy, clock-free and allocation-free",
    # Defect A: sorted inside add() meant O(n log n) per sample even when nobody read it.
    "private fun recomputeIfNeeded()" in files["highJitterShield"]
    and "var evaluations: Int = 0" in files["highJitterShield"]
    # Defect B: the wall clock jumps; the caller owns the timestamp. Checked against the object
    # body only — the chapter at the top of the file *names* the method it stopped using.
    and "System.currentTimeMillis()" not in files["highJitterShield"].split(
        "object HighJitterShield", 1
    )[1]
    and "nowMs: Long = sample.nowMs" in files["highJitterShield"]
    # No allocation after construction: two arrays, allocated once.
    and "private val ring: DoubleArray" in files["highJitterShield"]
    and "private val scratch: DoubleArray" in files["highJitterShield"]
    and "fun add(rttMs: Double)" in files["highJitterShield"],
)
check(
    "V207 the mitigation is continuous, bounded and remembers nothing stale",
    # Defect C: four fixed levels stepped the cadence by a third in one tick.
    "ALPHA_ATTACK" in files["highJitterShield"]
    and "ALPHA_RELEASE" in files["highJitterShield"]
    and "MIN_HOLD_MS" in files["highJitterShield"]
    # Defect D: an idle link stayed armed until the next reconnect.
    and "IDLE_AFTER_MS" in files["highJitterShield"]
    and "ALPHA_IDLE" in files["highJitterShield"]
    # The cost of mitigation is capped: worse links may not be measured without limit.
    and "MAX_PROBES_PER_MINUTE" in files["highJitterShield"]
    and "fun budgetedTicks(" in files["highJitterShield"]
    # One ladder for the burst, in the shield — not a copy of it in the test.
    and "MIN_BURST" in files["highJitterShield"]
    and "fun burstFor(level: Double): Int" in files["highJitterShield"],
)
check(
    "V206 the shield is wired into the route monitor, not left on a shelf",
    "HighJitterShield.RobustWindow()" in files["vpn"]
    and "fun observeHighJitter(" in files["vpn"]
    and "fun highJitterProbeCadenceTicks(" in files["vpn"]
    and "fun resetHighJitterShield()" in files["vpn"]
    and "HighJitterShield.DEGRADED_LEVEL" in files["vpn"]
    and "jitter-shield-verdict" in files["vpn"]
    and "jitter-shield-rerank-requested" in files["vpn"]
    # The plan is not decoration: the probe burst the shield asks for is the one that runs.
    and "highJitterPlan?.probeBurst" in files["vpn"],
)
check(
    "V206 the shield's claims are pinned by tests and written down",
    "class HighJitterShieldTest" in files["highJitterShieldTest"]
    and "one stalled handshake does not move the robust jitter but destroys the mean"
    in files["highJitterShieldTest"]
    and "a bimodal window reads as jittery, not as perfectly smooth"
    in files["highJitterShieldTest"]
    and "the level attacks fast and releases slowly" in files["highJitterShieldTest"]
    and "an idle link fades instead of staying armed" in files["highJitterShieldTest"]
    and "the probe budget is never exceeded at any level" in files["highJitterShieldTest"]
    and "statistics are recomputed once per change, not once per read or per sample"
    in files["highJitterShieldTest"]
    and "MARBLE_HIGH_JITTER_SHIELD_V206" in files["highJitterShieldDoc"]
    and "HIGH_JITTER_SHIELD_V206.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_CORE_OPTIONS_V211
# ---------------------------------------------------------------------------
# The fragment feature is deleted, not disabled: no page, no card, no learner, no generated
# dialer, and no settings key. A user who wants a shape on the wire writes it in the core's own
# options — which is exactly what the second half of this block pins.

check(
    "V211 no writer constructs a fragment outbound any more",
    "fragmentOutbound" not in files["hardener"]
    and "tlsFragmentOutbound" not in files["hardener"]
    and 'fragmentPackets' not in files["hardener"]
    and 'fragmentLength' not in files["hardener"]
    and '"fragment-direct"' not in files["hardener"]
    and '"tls-fragment"' not in files["hardener"]
    and "fragmentEnabled" not in files["repo"]
    and "settleTransportSession" not in files["repo"]
    # The imported-hop guard survives, because a hand-imported chain is still the user's config.
    and '"block", "direct", "dns-out"' in files["hardener"],
)


check(
    "V211 the sing-box wire policy keeps the core's own field names",
    "object SingBoxTransportPolicy" in files["singBoxWirePolicy"]
    and 'const val MultiplexField: String = "multiplex"' in files["singBoxWirePolicy"]
    and "fun multiplex(" in files["singBoxWirePolicy"]
    and "applyFragment" not in files["singBoxWirePolicy"]
    and "record_fragment" not in files["singBoxWirePolicy"]
    and 'val MARBLE_SMUX_PROTOCOLS: Set<String> = setOf("vless", "vmess", "trojan", "shadowsocks")'
    in files["singBoxBuilder"]
    and "protocol in MARBLE_SMUX_PROTOCOLS" in files["singBoxBuilder"],
)

check(
    "V211 the extra-JSON escape hatch is a total refusal or a clean merge",
    "protectedKeys: Set<String> = PROTECTED_KEYS" in files["coreOptions"]
    and "PROTECTED_KEYS: Set<String> = setOf(" in files["coreOptions"]
    # sing-box's routing block is called `route`, so the builder passes its own set: the Xray
    # names would have guarded the wrong key and left the computed rule graph replaceable.
    and "SINGBOX_PROTECTED_KEYS: Set<String> = setOf(" in files["coreOptions"]
    and "CoreOptions.SINGBOX_PROTECTED_KEYS" in files["singBoxBuilder"]
    and "applyXrayRoutingStrategy" not in files["hardener"]
    and "extra-json-refused" in files["hardener"]
    and "extra-json-refused" in files["singBoxBuilder"]
    and "extra-json-merged" in files["hardener"]
    and "extra-json-merged" in files["singBoxBuilder"],
)

check(
    "V211 the chapter is written down",
    "MARBLE_CORE_OPTIONS_V211" in files["coreOptionsDoc"]
    and "CORE_OPTIONS_V211.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_HOME_ONE_PING_V208 / MARBLE_HOME_ROUTE_PING_V210 / MARBLE_HOME_PING_CONTROLS_V212
# ---------------------------------------------------------------------------
# V208 collapsed the Home page to one ping verb and made the gauge and the deck pill displays;
# V210 kept that shape and changed the header's scope to the route on screen. V212 reopens the
# first decision, on the report that one of the two ping buttons on Home simply does nothing when
# it is pressed. The new contract is the inverse: every ping surface on the connection page is a
# control, and the verb it runs is a setting rather than a fact about its shape. What survives
# from V208/V210 is the part that was actually load-bearing — no transient status strip under the
# header, one door for the bulk sweep, and no widget inventing its own meaning for "ping".

check(
    "V208 the group ping writes its result into the route's own evidence",
    "private fun publishHomeRoutePing(" in files["repo"]
    and "publishHomeRoutePing(expanded)" in files["repo"]
    and "pingHomeGroup()" in files["repo"],
)


# ---------------------------------------------------------------------------
# MARBLE_SERVER_TILE_TRUTH_V210
# ---------------------------------------------------------------------------
# Two reports about the compact server boxes: a server that does not answer has to be told apart
# from one that does, and a long name must not grow the box it lives in. The first is a verdict
# over the measurement the page already holds; the second is a layout rule — one line, and a line
# that stretches to the row instead of the row stretching to it.

# ---------------------------------------------------------------------------
# MARBLE_FLOATING_ACTIONS_V210
# ---------------------------------------------------------------------------
# The chrome around a floating button was theme-aware; its face was not. An action is a token
# now, owned by the palette like the body, the hairline and the shadow — four verbs per theme,
# with the glyph ink scored against them rather than assumed white.

# ---------------------------------------------------------------------------
# MARBLE_SETTINGS_SECTIONS_V210
# ---------------------------------------------------------------------------
# Settings is a tree: main sections holding their own named sub-sections, closable from their
# headers. The state is one set of collapsed keys, owned above the page switch, and a section
# nobody has touched is open — so a section added later is open too.

# ---------------------------------------------------------------------------
# MARBLE_SETTINGS_TREE_V215 / MARBLE_TEXT_SCALE_V215 / MARBLE_HOME_PING_COLOUR_V215 /
# MARBLE_FLOATING_FACE_V215 / MARBLE_ATELIER_NOTICE_IN_CARD_V215 / MARBLE_PING_FIRST_VALUE_V215
# ---------------------------------------------------------------------------
check(
    "V215 the chapter is written down and pinned by its tests",
    "MARBLE_SETTINGS_TREE_V215" in files["settingsTreeDoc"]
    and "class TextScaleV215Test" in files["settingsTreeTest"]
    and "SETTINGS_TREE_TEXT_SCALE_V215.md" in files["readme"],
)

# The four V210 chapters are written down and pinned by tests, like every chapter before them.

# ---------------------------------------------------------------------------
# MARBLE_SETTINGS_ONE_LINE_COPY_V208
# ---------------------------------------------------------------------------
# Every settings description is one sentence. The rule is enforced where the text is drawn, so it
# also holds for copy that has not been written yet.

# ---------------------------------------------------------------------------
# MARBLE_SERVER_TILE_LAYOUT_V208
# ---------------------------------------------------------------------------


check(
    "V208 the four chapters of this pass are written down",
    all(
        marker in files["readme"]
        for marker in (
            "CORE_OPTIONS_V211.md",
            "SERVER_TILE_LAYOUT_V208.md",
            "HOME_ONE_PING_V208.md",
            "SETTINGS_ONE_LINE_COPY_V208.md",
        )
    )
    and "MARBLE_SERVER_TILE_LAYOUT_V208" in files["serverTileDoc"]
    and "MARBLE_HOME_ONE_PING_V208" in files["homeOnePingDoc"]
    and "MARBLE_SETTINGS_ONE_LINE_COPY_V208" in files["settingsCopyDoc"],
)

# ---------------------------------------------------------------------------
# MARBLE_ROUTE_ATELIER_V207
#
# The review's root finding was that the product had effects and no grammar: five silhouettes for one
# command, hue meaning brand in one file and state in another, a touch target defined by whichever card
# drew the control, and an animation switch some code paths honoured while others ignored it. None of
# that is a type error, which is exactly why it survived eleven redesigns — and why the fix is pinned
# here as well as in a unit test. These invariants do not check that the new code is pretty. They check
# that the rules have ONE owner, that no surface re-answers a question centrally, and that the chapter
# is written down. A future "nice tweak" that re-invents a per-style tone function fails right here.
# ---------------------------------------------------------------------------

# ---------------------------------------------------------------------------
# MARBLE_SERVER_TILE_PARITY_V212
# ---------------------------------------------------------------------------
# The compact box is an alternative silhouette for the same list, not a reduced server. V208 gave
# it its geometry and V210 its truth; this pins the two things the row had that the box did not —
# the measured address family and the server's own menu — because both are single lines a refactor
# can drop without changing any type.
# MARBLE_FAMILY_SCAN_UI_RETIRED_V220 — parity is now about the menu, not the family chip: the
# retirement removed the chip from both silhouettes at once, so neither answers what the other
# withholds. The shared menu slot is still the thing a refactor must not drop.

# ---------------------------------------------------------------------------
# MARBLE_MULTI_SOURCE_ROUTING_V212
# ---------------------------------------------------------------------------
# Routing reads a SET of geo databases, and a rule names a file — so the two invariants that keep
# this from breaking a connection are the canonical names on the primary (a fresh install routes
# from the bundled copy) and fail-closed emission (a token for a file that is not on disk is a
# config the core refuses to load).
check(
    "V212 routing reads a set of geo databases and fails closed",
    "fun tokensFor(settings: AppSettings, kind: Kind, tag: String): List<String>" in files["geoRegistry"]
    and 'const val PRIMARY_GEOIP_FILE: String = "geoip.dat"' in files["geoRegistry"]
    and 'const val PRIMARY_GEOSITE_FILE: String = "geosite.dat"' in files["geoRegistry"]
    and "const val MAX_SOURCES: Int = 6" in files["geoRegistry"]
    and "fun geoTokens(" in files["routingEngine"]
    and "if (file !in ready) return@filter false" in files["routingEngine"]
    and "settings.measuredGeoTagsByFile[file]" in files["routingEngine"]
    and "fun readyGeoAssetFiles(" in files["xray"]
    and "measuredGeoReadyFiles" in files["xray"]
    # The set is additive: enabling a source adds it, choosing a primary re-orders it, and neither
    # drops what was there — which is the defect the chapter exists to remove.
    and "fun withAdded(ids: List<String>, id: String): List<String>" in files["geoRegistry"]
    and "fun toggleGeoAssetSource(" in files["repo"]
    # The index answers which database a tag came from, so the simulator can say so.
    and "fun sourcesFor(" in files["geoIndex"]
    and "class GeoAssetRegistryV212Test" in files["geoRegistryTest"]
    and "class MultiSourceRoutingV212Test" in files["multiSourceTest"]
    and "MARBLE_MULTI_SOURCE_ROUTING_V212" in files["multiSourceDoc"]
    and "MULTI_SOURCE_ROUTING_V212.md" in files["readme"],
)

# The curated domestic layer is the product's own list, and it is a DIRECT rule set: it belongs
# only in the mode whose job is keeping domestic traffic here, and it is emitted last so the
# first-match-wins core takes a rule the user wrote over the product's opinion.
check(
    "V212 the domestic precision layer never outranks a rule the user wrote",
    "object IranPrecisionPack" in files["precisionPack"]
    and "fun matches(rawHost: String, precision: GeoPrecision): Boolean" in files["precisionPack"]
    # No CIDR ranges: a wrong Iranian block sends someone else's traffic out of the tunnel, and a
    # range this code cannot verify is a range it must not assert.
    and "0.0.0.0" not in files["precisionPack"]
    and "fun precisionActive(settings: AppSettings): Boolean" in files["routingEngine"]
    and "settings.routingMode == RoutingMode.GEO_DIRECT" in files["routingEngine"]
    and files["routingEngine"].index("applyPrecisionRules(rulesOut, settings, seen)")
    > files["routingEngine"].index("for (rule in emittableUserRules(settings))")
    # sing-box has no .dat, so it writes the same knowledge in its own idiom.
    and "domain_suffix" in files["singBoxBuilder"]
    and "applyPrecisionRules(rules, settings)" in files["singBoxBuilder"]
    and "class IranPrecisionPackV212Test" in files["precisionPackTest"],
)

# ---------------------------------------------------------------------------
# MARBLE_SURFACE_DEPTH_V212
# ---------------------------------------------------------------------------
# The V191 depth contract left HomeCloudCard and became a modifier any surface can wear, and the
# two full-screen dismissals answer the platform's predictive-back progress instead of snapping.

# ---------------------------------------------------------------------------
# Persistence and language for the whole pass
# ---------------------------------------------------------------------------
check(
    "V212 the preferences schema carries the new decisions",
    "const val PREFS_SCHEMA_VERSION = 3" in files["models"]
    and "if (from < 3)" in files["store"]
    and "geoAssetSourceIds" in files["store"]
    and "homePingGaugeAction" in files["store"]
    and "class HomePingControlsV212Test" in files["homePingActionTest"]
    and "MARBLE_HOME_PING_CONTROLS_V212" in files["homePingControlsDoc"]
    and "HOME_PING_CONTROLS_V212.md" in files["readme"],
)

check(
    "V212 the new controls speak Persian",
    '"Ping controls"' in files["persianLexicon"]
    and '"Measure every server"' in files["persianLexicon"]
    and '"Read several geo databases"' in files["persianLexicon"]
    and '"Domestic separation"' in files["persianLexicon"]
    and '"Latency gauge"' in files["persianLexicon"],
)

# ---------------------------------------------------------------------------
# MARBLE_NATIVE_ANDROID_V213
# ---------------------------------------------------------------------------
# Seven surfaces reported as "not Android": the boxes, the tabs, the servers, the flags, the
# settings, the options and the notifications. The chapter's answer is one measurement table, one
# component set that paints *only* platform roles, and a call-site sweep — so the invariant is
# that the table exists, that its numbers are the platform's, that the components read the scheme
# rather than a brand token, and that the surfaces which were rebuilt are still wearing them.



check(
    "V213 the notifications fill the fields the platform defines",
    "const val ACCENT = 0xFF0066CC.toInt()" in files["notifier"]
    and ".setColor(ACCENT)" in files["notifier"]
    and ".setSubText(statusSubText(text))" in files["notifier"]
    # V231 localizes the kind subtext: `kindSubText(kind)` is still the dictionary key, the
    # expression that reaches the builder is its translation.
    and ".setSubText(subText)" in files["notifier"]
    and "val subText = NotificationCopy.translate(kindLabel, language)" in files["notifier"]
    and ".setGroup(GROUP_ID)" in files["notifier"]
    and ".setLocalOnly(true)" in files["notifier"]
    and "setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)" in files["notifier"]
    and "R.drawable.ic_notification_stop" in files["notifier"]
    # A status channel that buzzes per live-stats update is the defect this removes.
    and "enableVibration(false)" in files["notifier"]
    and "setSound(null, null)" in files["notifier"]
    and "internal fun statusSubText(text: String): String" in files["notifier"]
    and "internal fun kindSubText(kind: SmartNotificationKind): String" in files["notifier"]
    # The platform's own back gesture and the keyboard's own resize, declared rather than worked
    # around.
    and 'android:enableOnBackInvokedCallback="true"' in files["manifest"]
    and 'android:windowSoftInputMode="adjustResize"' in files["manifest"],
)



# ---------------------------------------------------------------------------
# MARBLE_MERIDIAN_V221 — the flat chapter
# ---------------------------------------------------------------------------
# One switch has to reach every material. The failure this guards is not "flat looks wrong"; it is
# a build in which the new page toggles a local that only the cards V221 rebuilt happen to read,
# leaving half the product lifted while the other half is flat.



check(
    "V221 the power profiles are a bounded projection over the effective settings",
    "object CorePower" in files["corePower"]
    and "fun tune(" in files["corePower"]
    and "if (profile == PowerProfile.BALANCED) return base" in files["corePower"]
    and "fun muxSafeFor(" in files["corePower"]
    and "CorePower.tune(" in files["repo"]
    and "CorePower.muxSafeFor(profile)" in files["repo"]
    and "class CorePowerV221Test" in files["corePowerTest"]
    # No profile may touch identity: the projection reads them, never writes them.
    and "routingMode = " not in files["corePower"]
    and "dnsHijackEnabled = " not in files["corePower"]
    and "strictAddressFamily = " not in files["corePower"],
)


check(
    "V221 handshake fragmentation emits only the fork's client-side keys and never spoof",
    "const val RECORD_KEY: String = \"record_fragment\"" in files["fragmentPolicy"]
    and "const val FRAGMENT_KEY: String = \"fragment\"" in files["fragmentPolicy"]
    and "const val FALLBACK_KEY: String = \"fragment_fallback_delay\"" in files["fragmentPolicy"]
    and "FragmentPolicy.applyTo(tls, settings, quic = quicTransport, notes = notes)"
    in files["singBoxBuilder"]
    and "spoof" not in files["fragmentPolicy"].replace("`spoof`", "").replace("spoof_method", "")
    # REALITY is excluded because its ClientHello is the camouflage.
    and 'if (tls.optJSONObject("reality") == null)' in files["singBoxBuilder"],
)

check(
    "V221 the warm cache is bounded, expires and never caches a failure",
    "object ConnectWarmup" in files["connectWarmup"]
    and "const val TTL_MS: Long = 90_000L" in files["connectWarmup"]
    and "const val MAX_HOSTS: Int = 64" in files["connectWarmup"]
    and "if (resolved.isNotEmpty()) {" in files["connectWarmup"]
    and "if (key.isBlank() || addresses.isEmpty()) return" in files["connectWarmup"]
    and "ConnectWarmup.cached(host)" in files["probe"]
    and "ConnectWarmup.remember(host, candidates)" in files["probe"]
    and "warmRoutes()" in files["repo"]
    and "class MeridianV221Test" in files["meridianTest"],
)

check(
    "V221 Happy Eyeballs obeys its own setting instead of a hard-coded stagger",
    'val happyEyeballsDelayMs = settings.happyEyeballsTryDelayMs' in files["probe"]
    and "settings.adaptiveHappyEyeballsEnabled" in files["probe"]
    and "happyEyeballsDelayMs" in files["probe"],
)

check(
    "V221 the new options are persisted through the same normalisers that read them",
    'prefs.getString("accentTheme"' in files["store"]
    and 'prefs.getString("powerProfile"' in files["store"]
    and 'prefs.getString("fragmentStrategy"' in files["store"]
    and 'putString("accentTheme", parseFlatAccent(s.accentTheme).id)' in files["store"]
    and 'putString("powerProfile", parsePowerProfile(s.powerProfile).id)' in files["store"]
    and 'putString("fragmentStrategy", parseFragmentStrategy(s.fragmentStrategy).id)' in files["store"]
    and 'putBoolean("flatInterface", s.flatInterface)' in files["store"]
    and 'putBoolean("warmupOnLaunch", s.warmupOnLaunch)' in files["store"]
    and 'putBoolean("censorshipAutoApply", s.censorshipAutoApply)' in files["store"],
)


check(
    "V221 the chapter is written down and the new strings speak Persian",
    "MARBLE_MERIDIAN_V221" in files["meridianDoc"]
    and "MERIDIAN_V221.md" in files["readme"]
    and '"Censorship Lab" to "' in files["persianLexicon"]
    and '"Flat surfaces" to "' in files["persianLexicon"]
    and '"Accent" to "' in files["persianLexicon"]
    and '"Power" to "' in files["persianLexicon"],
)


production = "\n".join(
    value for key, value in files.items()
    if key not in {"build", "verify", "native"}
)

check(
    "V221 Automatic fragmentation is a network decision, not a document key",
    "fun effectiveStrategyId(storedStrategyId: String, censored: Boolean): String"
    in files["fragmentPolicy"]
    and "FragmentStrategy.AUTO -> Spec()" in files["fragmentPolicy"]
    and "FragmentPolicy.effectiveStrategyId(tuned.fragmentStrategy, censored)" in files["repo"],
)

check("no GlobalScope in production", "GlobalScope" not in production)


# MARBLE_M3_EXPRESSIVE_V240 design-system invariants (rebuilt from the old iOS tokens)
check(
    "legacy Aether/Meridian UI files are removed",
    not (ROOT / "app/src/main/java/com/marbleng/app/ui/Aether2026.kt").exists()
    and not (ROOT / "app/src/main/java/com/marbleng/app/ui/AetherTheme.kt").exists()
    and not (ROOT / "app/src/main/java/com/marbleng/app/ui/MarbleDesignSystem.kt").exists()
    and not (ROOT / "app/src/main/java/com/marbleng/app/ui/MarbleMeridian.kt").exists(),
)

check(
    "M3 Expressive theme entry, motion scheme, dynamic fallback schemes and 1dp dividers",
    "fun MarbleExpressiveTheme(" in files["marbleTheme"]
    and "MotionScheme.expressive()" in files["marbleTheme"]
    and "const val DIVIDER_THICKNESS_DP: Int = 1" in files["marbleTheme"]
    and "fun marbleFallbackLightScheme(" in files["marbleColor"]
    and "fun marbleFallbackDarkScheme(" in files["marbleColor"]
    and "#F8F9FA" in files["colorsXml"]
    and "@color/ios_background" in files["stylesXml"],
)

check(
    "Expressive list item uses RTL-mirrored chevron, row glyph and MarbleDivider",
    "fun MarbleListItem(" in files["marbleComponents"]
    and "MarbleGlyph.CHEVRON_LEFT" in files["marbleComponents"]
    and "LayoutDirection.Rtl" in files["marbleComponents"]
    and "fun MarbleDivider(" in files["marbleComponents"],
)

check(
    "MarbleApp wraps language, text scale and MarbleExpressiveTheme and binds all modular tabs",
    "ProvideMarbleLanguage(repo.settings.appLanguage)" in files["marbleApp"]
    and "ProvideMarbleTextScale(repo.settings.textScalePercent)" in files["marbleApp"]
    and "MarbleExpressiveTheme(" in files["marbleApp"]
    and "HomeScreen(" in files["marbleApp"]
    and "ServersScreen(" in files["marbleApp"]
    and "IpIdentityScreen(" in files["marbleApp"]
    and "SettingsScreen(" in files["marbleApp"]
    and "ServerDetailPage(" in files["marbleApp"]
    and "ServerAddSheet(" in files["marbleApp"],
)

check(
    "SettingsScreen dispatches every modular sub-page, About included",
    all(
        page in files["settingsScreen"]
        for page in (
            "SettingsConnectionModePage",
            "SettingsCoreEnginePage",
            "SettingsTunnelDatapathPage",
            "SettingsPowerProfilePage",
            "SettingsRoutingPage",
            "SettingsDnsAndFamilyPage",
            "SettingsSplitTunnelPage",
            "SettingsCensorshipLabPage",
            "SettingsPingTestingPage",
            "SettingsAutoSelectorPage",
            "SettingsIdentityLocationPage",
            "SettingsAppearancePage",
            "SettingsLanguageAndFontPage",
            "SettingsTabBarPage",
            "SettingsHomeLayoutPage",
            "SettingsSubscriptionsPage",
            "SettingsBackupRestorePage",
            "SettingsNotificationsPage",
            "SettingsDiagnosticsPage",
            # MARBLE_ABOUT_PAGE_V258 — About is a route of its own now, and the hub's corner
            # button opens it; what this invariant still asks is that Settings *dispatches* it.
            "AboutScreen(",
        )
    ),
)

# ---------------------------------------------------------------------------
# MARBLE_NOTIFICATION_COUNCIL_V231 — the notification app, audited by five experts
# ---------------------------------------------------------------------------
# The critique's verdict was that the notification *system* existed but the notification *app* did
# not: one English voice for a bilingual product, three channels for five kinds of event, no
# grouping, no state, no count, an unbounded cooldown table, and a settings page that described a
# notification it never showed. The invariants below pin the rebuilt pieces, each one traceable to a
# finding in `docs/NOTIFICATION_COUNCIL_V231.md`.

check(
    "V231 the channel taxonomy is one table of four channels",
    "enum class NotificationChannelKey(val id: String)" in files["notificationCopy"]
    and 'CONNECTION("marbleng-vpn")' in files["notificationCopy"]
    and 'ALERTS("marbleng-smart")' in files["notificationCopy"]
    and 'PRIVACY("marbleng-privacy")' in files["notificationCopy"]
    and 'UPDATES("marbleng-updates")' in files["notificationCopy"]
    and "val menuOrder: List<NotificationChannelKey> = listOf(CONNECTION, ALERTS, PRIVACY, UPDATES)"
    in files["notificationCopy"]
    # Android stores the ids on the installed device: a renamed channel is a second channel.
    and 'const val CHANNEL_CONNECTION = "marbleng-vpn"' in files["notifier"]
    and 'const val CHANNEL_PRIVACY = "marbleng-privacy"' in files["notifier"],
)

check(
    "V231 one word per connection state, in both languages",
    "enum class ConnectionStatus" in files["notifier"]
    and "fun statusTitle(status: ConnectionStatus, language: NotificationLanguage): String"
    in files["notificationCopy"]
    and "fun statusSubText(status: ConnectionStatus, language: NotificationLanguage): String"
    in files["notificationCopy"]
    and "data class ConnectionNotificationState(" in files["notifier"]
    and "fun signature(" in files["notifier"]
    and "themeId: String = NotificationTheme.DEFAULT_ID" in files["notifier"],
)

check(
    "V231 the ongoing item is built from state, not from a joined string",
    "fun connectionNotification(" in files["notifier"]
    and "state: ConnectionNotificationState" in files["notifier"]
    # MARBLE_SHADE_ATELIER_V234 — the chronometer is a view in the drawn layout now.
    and "views.setChronometer(" in files["shadeView"]
    and "builder.setUsesChronometer(false)" in files["notifier"]
    and ".setProgress(0, 0, true)" in files["notifier"]
    and "R.drawable.ic_notification_reconnect" in files["notifier"]
    and "ACTION_RECONNECT_LAST" in files["notifier"]
    and "ACTION_RECONNECT_LAST" in files["main"]
    # A notification may not write its own metrics: the service hands over the state.
    and "private fun connectionState(" in files["vpn"]
    and "private fun publishStatus(" in files["vpn"]
    and "private fun promoteStatus(" in files["vpn"]
    and "publishStatus(ConnectionStatus.PROTECTED)" in files["vpn"]
    and "notifier.updateConnection(NOTIFY, connectionState(" in files["vpn"]
    and "SmartNotifier.formatRate(" not in files["vpn"],
)

check(
    "V231 an unchanged status never reaches SystemUI",
    "class ConnectionSignatureGate" in files["notificationCopy"]
    and "connectionGate.allow(state.signature(language, themeSource().id), now)" in files["notifier"]
    and "if (!connectionGate.allow(" in files["notifier"],
)

check(
    "V231 alerts are grouped, counted, bounded and id-stable",
    "fun postSummary(language: NotificationLanguage)" in files["notifier"]
    and ".setGroupSummary(true)" in files["notifier"]
    and "class NotificationCooldown" in files["notificationCopy"]
    and "private val cooldowns = NotificationCooldown()" in files["notifier"]
    and "class NotificationIdAllocator" in files["notificationCopy"]
    and "private val ids = NotificationIdAllocator(" in files["notifier"]
    # The unbounded table and the hash-only id are what the council removed.
    and "ConcurrentHashMap<String, Long>" not in files["notifier"]
    and "eventKey.hashCode()" not in files["notifier"],
)

check(
    "V231 privacy has its own channel and can be told to stay quiet",
    "NotificationManager.IMPORTANCE_HIGH" in files["notifier"]
    and "NotificationChannelKey.PRIVACY" in files["notifier"]
    and "if (s.notifyPrivacyHeadsUp) CHANNEL_PRIVACY else CHANNEL_SMART" in files["notifier"]
    and "val notifyPrivacyHeadsUp: Boolean = true" in files["models"]
    and 'prefs.getBoolean("notifyPrivacyHeadsUp", true)' in files["store"]
    and '.putBoolean("notifyPrivacyHeadsUp", s.notifyPrivacyHeadsUp)' in files["store"],
)

check(
    "V231 the session clock is a switch and a platform chronometer",
    "val notificationSessionTimer: Boolean = true" in files["models"]
    and 'prefs.getBoolean("notificationSessionTimer", true)' in files["store"]
    and '.putBoolean("notificationSessionTimer", s.notificationSessionTimer)' in files["store"]
    and "showTimer = current.notificationSessionTimer" in files["vpn"]
    and "Session Clock" in files["settingsSystem"]
    # MARBLE_SHADE_ATELIER_V234 — the same switch now drives the chronometer *inside* the drawn
    # view, and the header's own clock is switched off so the item never shows two of them.
    and "builder.setUsesChronometer(false)" in files["notifier"]
    and "fun clockVisible(status: ConnectionStatus, showTimer: Boolean): Boolean"
    in files["shadeDesign"],
)

check(
    "V231 a Persian app posts Persian notifications, bidi-safe",
    "fun languageFor(appLanguageId: String?, deviceLanguage: String?): NotificationLanguage"
    in files["notificationCopy"]
    and "fun isolate(text: String): String" in files["notificationCopy"]
    and "const val RLM: Char = " in files["notificationCopy"]
    and "fun translate(text: String, language: NotificationLanguage): String"
    in files["notificationCopy"]
    and "private val FaCopy: Map<String, String>" in files["notificationCopy"]
    # The channel table is rewritten when the language changes, so Android's own screen agrees.
    and "fun ensureChannels(language: NotificationLanguage = resolveLanguage())" in files["notifier"]
    and "channelsLanguage == language" in files["notifier"]
    and "NotificationCopy.channelTitle(NotificationChannelKey.CONNECTION, language)"
    in files["notifier"]
    and "languageSource = { settings.appLanguage }" in files["repo"]
    and "languageSource = {" in files["vpn"],
)

check(
    "V231 a notification tap opens the page that can act on it",
    "const val EXTRA_PAGE = " in files["notifier"]
    and "private fun openAppIntent(route: NotificationRoute, language: NotificationLanguage)"
    in files["notifier"]
    and ".setData(Uri.parse(" in files["notifier"]
    # Distinct request codes per route: FLAG_UPDATE_CURRENT on one code would rewrite the extras
    # of every notification already in the shade.
    and "REQUEST_OPEN_BASE + route.ordinal" in files["notifier"]
    and "handleNotificationIntent(" in files["main"]
    and "app.repo.requestNotificationPage(page)" in files["main"]
    and "repo.consumeNotificationPage()" in files["marbleApp"]
    and "SettingsDestination.NOTIFICATIONS_BG" in files["marbleApp"],
)

check(
    "V231 the settings page shows what the shade will show",
    "fun SettingsNotificationsPage(" in files["settingsSystem"]
    and "private fun NotificationPreviewCard(repo: AppRepository)" in files["settingsSystem"]
    and "NotificationCopy.telemetryCompact(" in files["settingsSystem"]
    and "NotificationCopy.statusTitle(status, NotificationLanguage.EN)" in files["settingsSystem"]
    and "NotificationChannelKey.menuOrder.forEachIndexed" in files["settingsSystem"]
    and "Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS" in files["settingsSystem"]
    and "Settings.EXTRA_CHANNEL_ID" in files["settingsSystem"]
    and "s.notifyNetworkChanges" in files["settingsSystem"]
    and "s.notifyCoreUpdates" in files["settingsSystem"]
    and "s.notifyPrivacyHeadsUp" in files["settingsSystem"]
    and "s.notificationSessionTimer" in files["settingsSystem"]
    and "Turn on Smart Event Alerts to send a test" in files["settingsSystem"],
)

check(
    "V231 the switches that had no producer now have one",
    # `notifyCoreUpdates` was a switch no code ever raised an alert for.
    "notifier.alert(\n                    SmartNotificationKind.CORE" in files["repo"]
    and '"App update available"' in files["repo"]
    # The post-update notice was a silent-channel alert with no action.
    and "SmartNotifier(context, languageSource = { language }).restoreNotice()" in files["receiver"]
    and "fun restoreNotice(language: NotificationLanguage = resolveLanguage())" in files["notifier"]
    and "NotificationCopy.actionRestore(language)" in files["notifier"],
)

check(
    "V231 the copy engine is tested on the host JVM",
    "class NotificationCopyV231Test" in files["notificationTest"]
    and "fun anUnchangedStatusNeverReachesSystemUi()" in files["notificationTest"]
    and "fun everyEventKeyKeepsAStableCollisionFreeId()" in files["notificationTest"]
    and "fun thePersianDictionaryTranslatesKnownCopyAndNeverTransliterates()"
    in files["notificationTest"]
    and "fun ellipsisNeverSplitsAGraphemeAndNeverLeavesADanglingWord()" in files["notificationTest"],
)

check(
    "V231 the council chapter is written down and linked",
    "MARBLE_NOTIFICATION_COUNCIL_V231" in files["notificationCopy"]
    and "NOTIFICATION_COUNCIL_V231.md" in files["readme"]
    and "## ۱. ترکیب شورا" in files["notificationDoc"]
    and "## ۴. جدول اجرا" in files["notificationDoc"],
)

# MARBLE_PERSIAN_DOCK_AND_SHADE_COUNCIL_V232 — the council's voted corrections.
check(
    "V232 Persian unknowns stay readable instead of being transliterated",
    "return text" in files["persianLexicon"]
    and "faTransliterate" not in files["persianLexicon"]
    and "faFallback" not in files["persianLexicon"]
    and "unknownEnglishCopyIsNeverFalselyTransliterated" in files["persianTest"],
)

check(
    "V258 the dock is one floating capsule, and the air under it is the only thing left to choose",
    # The attached bar is deleted, not hidden: the enum, its parser and the second half of the
    # preference string are gone, and nothing in production can name a presentation again.
    "enum class DockPresentation" not in files["dockModel"]
    and "parseDockPresentation" not in files["dockModel"]
    and "fun encodeDockPreference(size: DockSize): String = size.id" in files["dockModel"]
    and "DockPresentation" not in files["marbleApp"]
    and "DockPresentation" not in files["dockStore"]
    and "DockPresentation" not in files["dockSettings"]
    and "encodeDockPreference(parseDockSize(" in files["dockStore"]
    and '"dockSize"' in files["dockStore"]
    # The editor lost the position row and the two switches at the same time.
    and "Bottom Bar Position" not in files["dockSettings"]
    and "dockShowIcons" not in files["dockSettings"]
    and "dockShowLabels" not in files["dockSettings"]
    and "aPreferenceWrittenBeforeV258KeepsItsSizeAndLosesItsRetiredWord" in files["dockTest"],
)

check(
    "V232 the connection shade owns route management",
    # MARBLE_NOTIFICATION_SWITCH_V234 — V232 shipped two actions that *opened* the pickers. The
    # council's request on 2026-10-26 (V234) was to do the switch inside the shade itself, so the
    # invariant keeps its subject — the shade can change the server and the subscription — and
    # asserts the stronger mechanism: two service verbs that move the live tunnel, plus the page
    # routes the shade can still deep-link to for the long tail (alerts, taps).
    "fun actionNextServer(language: NotificationLanguage)" in files["notificationCopy"]
    and "fun actionNextSubscription(language: NotificationLanguage)" in files["notificationCopy"]
    and "fun actionChangeServer(language: NotificationLanguage)" in files["notificationCopy"]
    and "fun actionChangeSubscription(language: NotificationLanguage)" in files["notificationCopy"]
    and "cycleIntent(NotificationCycleKind.SERVER)" in files["notifier"]
    and "cycleIntent(NotificationCycleKind.SUBSCRIPTION)" in files["notifier"]
    and "NotificationRoute.SERVERS -> MarbleRootTab.SERVERS" in files["marbleApp"]
    and 'SERVERS("servers")' in files["notificationCopy"],
)

check(
    "V232 the five-role review, Persian copy and regression tests are documented",
    "class PersianLocalizationV232Test" in files["persianTest"]
    # MARBLE_FLOATING_DOCK_V258 renamed this file: it now pins the *retirement* of the
    # presentation preference, not the preference.
    and "class DockRetirementV258Test" in files["dockTest"]
    and "| نرگس |" in files["dockCouncilDoc"]
    and "رأی: **۵ از ۵**" in files["dockCouncilDoc"]
    and "PERSIAN_DOCK_AND_SHADE_COUNCIL_V232.md" in files["readme"],
)

# MARBLE_PERSIAN_CONNECT_DOCK_COUNCIL_V233 — Persian is complete, the three buttons are
# independent, and the dock line has a measured home.

def v233_lexicon_keys():
    """Every whole-string key of the base dictionary AND the warm-voice layer."""
    return set(
        re.findall(
            r'^\s*"((?:[^"\\]|\\.)*)"\s+to\s+',
            files["persianLexicon"],
            re.M,
        )
    )


v233_known = v233_lexicon_keys()
v233_known_lower = {key.lower() for key in v233_known}
v233_ui_sources = sorted(
    (ROOT / "app/src/main/java/com/marbleng/app/ui").glob("*.kt")
)
v233_trx_literal = re.compile(r'\btrx\(\s*"((?:[^"\\]|\\.)*)"\s*\)')
v233_message_literal = re.compile(r'\b(?:message|setRuntimeMessage)\s*(?:=\s*|\(\s*)"((?:[^"\\]|\\.)*)"')

v233_untranslated = set()
for v233_path in v233_ui_sources:
    if v233_path.name in ("MarblePersianLexicon.kt", "MarbleStrings.kt"):
        continue
    v233_source = v233_path.read_text(encoding="utf-8")
    for v233_pattern in (v233_trx_literal, v233_message_literal):
        for v233_literal in v233_pattern.findall(v233_source):
            if "$" in v233_literal or "\\" in v233_literal or not v233_literal.strip():
                continue
            if v233_literal in v233_known or v233_literal.lower() in v233_known_lower:
                continue
            v233_untranslated.add(v233_literal)

for v233_source_key in ("repo", "main"):
    for v233_literal in v233_message_literal.findall(files[v233_source_key]):
        if "$" in v233_literal or "\\" in v233_literal or not v233_literal.strip():
            continue
        if v233_literal in v233_known or v233_literal.lower() in v233_known_lower:
            continue
        v233_untranslated.add(v233_literal)

# The permission dialog builds its strings inside trx(if (...) ... else ...), so the single-literal
# scanner above cannot see them. They are named explicitly here.
v233_permission_copy = [
    "Allow VPN connection",
    "Allow notifications",
    "MarbleNG needs Android's VPN permission to establish a protected tunnel on this device.",
    "Allow status notifications so Android keeps your active VPN session visible and reliable.",
    "Your traffic stays private on-device and only leaves through the server you choose.",
    "You can customize or mute optional alerts anytime in Settings.",
]

check(
    "V233 every UI literal and every repository message has a real Persian sentence",
    len(v233_known) >= 1900
    and not v233_untranslated
    and all(copy in v233_known for copy in v233_permission_copy),
)

check(
    "V233 the friendly voice and the live-message engine are real layers",
    "private val FaFriendlyVoice" in files["persianLexicon"]
    and "private val FaEffectiveLexicon: Map<String, String> = FaLexicon + FaFriendlyVoice"
    in files["persianLexicon"]
    and "private fun faTranslateDynamic" in files["persianLexicon"]
    and "private val FaRuntimePatterns" in files["persianLexicon"]
    and 'private const val FA_SEGMENT = " • "' in files["persianLexicon"]
    and "fun faIsolate" in files["persianLexicon"]
    and '"Connect" to "بزن وصل شو"' in files["persianLexicon"]
    and "connect = \"بزن وصل شو\"" in files["strings"]
    and "readyToConnect = \"آماده‌ای؟ بزن بریم\"" in files["strings"],
)

check(
    "V233 language is provided to the whole window, not just one page",
    "ProvideMarbleLanguage(app.repo.settings.appLanguage)" in files["main"]
    and "ProvideMarbleTextScale(app.repo.settings.textScalePercent)" in files["main"]
    and "ConnectionPermissionDialog(" in files["main"]
    and "fun ProvideMarbleLanguage(" in files["strings"]
    and "LocalMarbleTextScaleApplied" in files["textScale"]
    and "trx(error)" in files["v233PermissionDialog"],
)

check(
    "V233 the Quick Settings tile speaks the selected language",
    "object QuickTileCopy" in files["v233QuickTileCopy"]
    and "NotificationCopy.languageFor(appLanguageId, deviceLanguage)" in files["v233QuickTileCopy"]
    and "QuickTileCopy.label(repo.state, language)" in files["tile"]
    and "QuickTileCopy.subtitle(repo.state, repo.stateDetail, lastName, language)" in files["tile"]
    and "QuickTileCopy.contentDescription(" in files["tile"]
    and '"MarbleNG • Connecting"' not in files["tile"]
    and '"Connect once in app"' not in files["tile"]
    and "class QuickTileCopyV233Test" in files["v233QuickTileTest"],
)

check(
    "V233 the active dock line is measured, centred and no longer offset (retired by V245)",
    "object DockIndicatorSpec" in files["v233DockSpec"]
    and "const val SLOT_DP: Int = 6" in files["v233DockSpec"]
    and "const val WIDTH_DP: Int = 18" in files["v233DockSpec"]
    and "fun allFit(): Boolean" in files["v233DockSpec"]
    and "DockIndicatorSpec.barHeightDp(size)" in files["liquidDockModel"]
    # MARBLE_LIQUID_DOCK_V245 — the bar is a glass pill now and the measured blue line is retired
    # from the app. The spec and its test stay as the record of "measured instead of offset";
    # nothing may quietly draw the line again.
    and "fun DockActiveIndicator(" not in files["marbleApp"]
    and "DockIndicatorSpec.SLOT_DP.dp" not in files["marbleApp"]
    and "DockActiveIndicator(visible = isSelected, color = activeColor)" not in files["marbleApp"]
    and "offset(y = 10.dp)" not in files["marbleApp"]
    and "Spacer(Modifier.height(3.dp))" not in files["marbleApp"]
    and "class DockIndicatorSpecV233Test" in files["v233DockTest"],
)

check(
    "V233 the five-role council, its copy, and its regression tests are recorded",
    "| نرگس |" in files["v233CouncilDoc"]
    and "رأی: **۵ از ۵**" in files["v233CouncilDoc"]
    and "## ۵. جدول اجرا" in files["v233CouncilDoc"]
    and "PERSIAN_CONNECT_DOCK_COUNCIL_V233.md" in files["readme"]
    and "class PersianCoverageV233Test" in files["v233PersianTest"]
    and "fun theLabelsThatUsedToStayEnglishNowHaveRealPersianSentences()" in files["v233PersianTest"],
)

# ---------------------------------------------------------------------------
# MARBLE_NOTIFICATION_SWITCH_V234 — the shade changes the server and the subscription itself
# ---------------------------------------------------------------------------

check(
    "V234 the route cycle is a pure decision with three rules",
    "MARBLE_NOTIFICATION_SWITCH_V234" in files["routeCycle"]
    and "data class CycleRoute(" in files["routeCycle"]
    and "enum class NotificationCycleKind(val id: String)" in files["routeCycle"]
    and "fun next(" in files["routeCycle"]
    and "fun nextServer(" in files["routeCycle"]
    and "fun nextSubscription(" in files["routeCycle"]
    and "fun routeLine(route: String, source: String): String" in files["routeCycle"]
    # The three rules: never dead, library order, an honest null.
    and "if (order.size <= 1) return nextServer(routes, currentId, currentSourceId)"
    in files["routeCycle"]
    and "if (list.size == 1) return null" in files["routeCycle"]
    and "class NotificationRouteCycleV234Test" in files["routeCycleTest"]
    and "fun aSingleNodeSubscriptionFallsBackToTheWholeLibrary()" in files["routeCycleTest"]
    and "fun aLibraryWithOneSubscriptionStillMoves()" in files["routeCycleTest"],
)

check(
    "V234 the shade's two verbs reach the running service, not a page",
    "const val ACTION_CYCLE_SERVER = " in files["vpn"]
    and "const val ACTION_CYCLE_SUBSCRIPTION = " in files["vpn"]
    and "ACTION_CYCLE_SERVER,\n                ACTION_CYCLE_SUBSCRIPTION -> {" in files["vpn"]
    and "private fun cycleRoute(kind: NotificationCycleKind)" in files["vpn"]
    and "repo.notificationCycleRoute(kind)" in files["vpn"]
    and "startConnection(target.id, target.subscriptionId, activeMode)" in files["vpn"]
    and "CYCLE_MIN_INTERVAL_MS" in files["vpn"]
    and "fun notificationCycleRoute(kind: NotificationCycleKind): ProxyProfile?" in files["repo"]
    and "NotificationRouteCycle.next(" in files["repo"]
    and "cycleIntent(NotificationCycleKind.SERVER)" in files["notifier"]
    and "cycleIntent(NotificationCycleKind.SUBSCRIPTION)" in files["notifier"]
    # Two verbs sharing a request code are one PendingIntent: the ids and the data URI keep them apart.
    and "REQUEST_CYCLE_BASE + kind.ordinal" in files["notifier"]
    and "marbleng://cycle/" in files["notifier"]
    and "ACTION_CYCLE_SERVER" in files["notifier"]
    and "ACTION_CYCLE_SUBSCRIPTION" in files["notifier"]
    # The old behaviour — a verb that only opened a page — must not come back on its own.
    and "openAppIntent(NotificationRoute.SERVERS, language)" not in files["notifier"]
    and "openAppIntent(NotificationRoute.SUBSCRIPTIONS, language)" not in files["notifier"]
    and "DETAIL_NO_OTHER_SERVER: String" in files["notificationCopy"]
    and "DETAIL_NO_OTHER_SUBSCRIPTION: String" in files["notificationCopy"],
)

check(
    "V234 the live subscription is part of the state and of its signature",
    "val subscriptionName: String = " in files["notifier"]
    and "append(subscriptionName).append('|')" in files["notifier"]
    and "subscriptionName = activeRouteSourceName()" in files["vpn"]
    and "private fun activeRouteSourceName(): String" in files["vpn"]
    and "NotificationRouteCycle.routeLine(route, source)" in files["notifier"]
    # A permission that cannot move anything still answers in the same item.
    and "publishStatus(lastPublishedStatus, detail = detail)" in files["vpn"]
    and "NotificationCopy.cycleEmptyEnglish(kind)" in files["vpn"],
)

# ---------------------------------------------------------------------------
# MARBLE_SHADE_ATELIER_V234 — the ongoing item is drawn, not assembled
# ---------------------------------------------------------------------------

v234_ltr_ids = set(re.findall(r'@\+id/(notif_[a-z_]+)', files["shadeLayout"]))
v234_rtl_ids = set(re.findall(r'@\+id/(notif_[a-z_]+)', files["shadeLayoutRtl"]))
v234_required_ids = {
    "notif_root",
    "notif_badge",
    "notif_title",
    "notif_route",
    "notif_clock",
    "notif_progress",
    "notif_telemetry_row",
    "notif_ping",
    "notif_down",
    "notif_up",
}
v234_badges = sorted(set(re.findall(r'R\.drawable\.(notif_badge_[a-z]+)', files["shadeView"])))

check(
    "V234 the ongoing item is drawn by a RemoteViews layout, not a paragraph",
    "MARBLE_SHADE_ATELIER_V234" in files["shadeDesign"]
    and "MARBLE_SHADE_ATELIER_V234" in files["shadeView"]
    and "fun badge(status: ConnectionStatus): ShadeBadge" in files["shadeDesign"]
    and "fun clockVisible(status: ConnectionStatus, showTimer: Boolean): Boolean"
    in files["shadeDesign"]
    and "fun progressVisible(status: ConnectionStatus): Boolean" in files["shadeDesign"]
    and "fun telemetryVisible(status: ConnectionStatus, showTelemetry: Boolean): Boolean"
    in files["shadeDesign"]
    and "fun chronometerBase(sessionStartedAtMs: Long, nowWallMs: Long, nowElapsedMs: Long): Long"
    in files["shadeDesign"]
    and "RemoteViews(context.packageName, layout)" in files["shadeView"]
    and "R.layout.notification_tunnel_rtl" in files["shadeView"]
    and "views.setChronometer(" in files["shadeView"]
    and "views.setTextViewText(" in files["shadeView"]
    and "views.setTextColor(" in files["shadeView"]
    and "NotificationCompat.DecoratedCustomViewStyle()" in files["notifier"]
    and "setCustomContentView(shade.compact)" in files["notifier"]
    and "setCustomBigContentView(shade.expanded)" in files["notifier"]
    # One style only: `setStyle` is singular, and a second call steals the decorator.
    and files["notifier"].index("NotificationCompat.DecoratedCustomViewStyle()")
    < files["notifier"].index("setCustomBigContentView(shade.expanded)")
    and "NotificationCompat.BigTextStyle()" not in files["notifier"].split(
        "fun connectionNotification(\n        state: ConnectionNotificationState", 1
    )[-1].split("fun connectionNotification(title: String", 1)[0]
    # The two-line rule the drawn view uses instead of a paragraph.
    and "val secondLine = if (detail.isNotEmpty()) detail else routeLine" in files["notifier"]
    and "class NotificationShadeDesignV234Test" in files["shadeTest"]
    and "fun theClockAndTheRailNeverShareTheShade()" in files["shadeTest"]
    and "fun theChronometerBaseIsMonotonicNotWallClock()" in files["shadeTest"],
)

check(
    "V234 the drawn layout is RemoteViews-safe and has a Persian twin",
    v234_ltr_ids == v234_rtl_ids
    and v234_required_ids <= v234_ltr_ids
    and 'android:layoutDirection="rtl"' in files["shadeLayoutRtl"]
    and 'android:layoutDirection="rtl"' not in files["shadeLayout"]
    # Only the views SystemUI can inflate: no ConstraintLayout, no custom widget, no Compose.
    and "<androidx." not in files["shadeLayout"]
    and "<androidx." not in files["shadeLayoutRtl"]
    and "ConstraintLayout" not in files["shadeLayout"]
    and "<Chronometer" in files["shadeLayout"]
    and "<ProgressBar" in files["shadeLayout"]
    and len(v234_badges) == 5
    and all(
        (ROOT / f"app/src/main/res/drawable/{name}.xml").is_file() for name in v234_badges
    )
    # The two new verbs have their own marks, on the same 24-unit grid.
    and 'android:viewportWidth="24"' in files["switchIcon"]
    and 'android:viewportWidth="24"' in files["sourceIcon"]
    and "ic_notification_switch" in files["notifier"]
    and "ic_notification_source" in files["notifier"],
)

check(
    "V234 the switch, the mirror and the drawing are recorded and linked",
    "MARBLE_NOTIFICATION_SWITCH_V234" in files["v234Doc"]
    and "| سارا |" in files["v234Doc"]
    and "## ۵. جدول اجرا" in files["v234Doc"]
    and "## ۶. آنچه عمداً انجام نشد" in files["v234Doc"]
    and "NOTIFICATION_SWITCH_AND_SHADE_V234.md" in files["readme"]
    and "MARBLE_NOTIFICATION_SWITCH_V234" in files["notificationCopy"],
)

# MARBLE_LATEST_VERSION_RULE_V235 — one update rule everywhere something updates: the newest
# *published* (non-draft) version wins by published_at, beta or release, with the version as the
# same-instant tie-break and (in the app) the downgrade guard. These checks exist so no surface
# can grow a second definition of "latest" again: no channel filter in the core updater, no
# stable-only endpoint in the app, no compatibility-line cap as the toolchain's target.
_v235_lock = json.loads(files["coreLock"])
_v235_cores = ("xray", "hev", "singbox", "tun2socks")
_v235_fixtures = (
    "XTLS__Xray-core",
    "heiher__hev-socks5-tunnel",
    "shtorm-7__sing-box-extended",
    "xjasonlyu__tun2socks",
)
check(
    "V235 the core updater picks by publication time, never by label",
    "MARBLE_LATEST_VERSION_RULE_V235" in files["coreUpdater"]
    and "select(.draft == false)" in files["coreUpdater"]
    and "(.published_at // .created_at" in files["coreUpdater"]
    and "sort_by([.at, (.tag | vkey)])" in files["coreUpdater"]
    # The retired channel filters must not come back as eligibility rules.
    and "prerelease == true" not in files["coreUpdater"]
    and "prerelease == false" not in files["coreUpdater"]
    and "xray_channel" not in files["coreUpdater"]
    and "--resolve-only" in files["coreUpdater"]
    and "MARBLE_RELEASES_FIXTURE_DIR" in files["coreUpdater"]
    and "::warning::" in files["coreUpdater"]
    and "resolve_singbox_commit" in files["coreUpdater"],
)

check(
    "V235 every branch of the one rule is proven offline in PR verification",
    "MARBLE_LATEST_VERSION_RULE_V235" in files["coreRuleTest"]
    and "expect xray" in files["coreRuleTest"]
    and "v26.10.21" in files["coreRuleTest"]
    and "2.20.0-beta1" in files["coreRuleTest"]
    and all(
        (ROOT / f"scripts/testdata/core-lock-rule/{name}.json").is_file()
        for name in _v235_fixtures
    )
    and "./scripts/test-core-lock-rule.sh" in files["verify"]
    and "scripts/inject-singbox-android-fix.py" in files["updateCores"],
)

check(
    "V235 the lock stamps the rule and carries full provenance for all four cores",
    _v235_lock.get("rule") == "latest-published"
    and all("channel" not in _v235_lock[c] for c in _v235_cores)
    and all(len(_v235_lock[c].get("commit", "")) == 40 for c in _v235_cores)
    and all("T" in _v235_lock[c].get("publishedAt", "") for c in _v235_cores)
    and all(isinstance(_v235_lock[c].get("prerelease"), bool) for c in _v235_cores)
    and '[[ "$(jq -r \'.rule\' core-lock.json)" == "latest-published" ]]' in files["verify"]
    and '[[ "$(jq -r \'.rule\' core-lock.json)" == "latest-published" ]]' in files["updateCores"],
)

check(
    "V235 the in-app update check runs the same one rule",
    "object LatestReleaseRule" in files["latestRule"]
    and "fun newest(candidates: List<Candidate>): Candidate?" in files["latestRule"]
    and "fun isUpdate(candidateTag: String, currentVersion: String): Boolean"
    in files["latestRule"]
    and "fun compareVersions(left: String, right: String): Int" in files["latestRule"]
    and "LatestReleaseRule.newest(candidates)" in files["repo"]
    and "LatestReleaseRule.isUpdate(tag, BuildConfig.VERSION_NAME)" in files["repo"]
    and "releases?per_page=30" in files["repo"]
    # The stable-only endpoint and the x.y.z-only parser were the old rule's two halves.
    and "releases/latest" not in files["repo"]
    and "parseStableSemver" not in files["repo"]
    and "class LatestReleaseRuleV235Test" in files["latestRuleTest"]
    and "fun aStablePublishedAfterABetaIsTheUpdate()" in files["latestRuleTest"]
    and "fun aBetaPublishedAfterAStableIsTheUpdate()" in files["latestRuleTest"]
    and "fun aDraftNeverWinsEvenWhenItIsNewest()" in files["latestRuleTest"],
)

check(
    "V235 the toolchain targets newest published with the line as compile fallback",
    "MARBLE_LATEST_VERSION_RULE_V235" in files["resolveToolchain"]
    and '"--in-line-only"' in files["resolveToolchain"]
    and "def resolve(offline: bool = False, in_line_only: bool = False)"
    in files["resolveToolchain"]
    and "--in-line-only --write" in files["updateToolchain"]
    and "steps.compile_newest.outcome == 'failure'" in files["updateToolchain"]
    and "python3 scripts/resolve-toolchain.py --write" in files["updateToolchain"]
    and ":app:compileDebugKotlin" in files["updateToolchain"]
    and "git push origin HEAD:main" in files["updateToolchain"],
)

# MARBLE_WEIGHT_LADDER_V235 — one weight per role, each rung a real bundled face. The spec is
# plain primitives in the theme file (JVM-pinnable), the family registers exactly those faces,
# and the ladder's ordering is asserted by the unit test these anchors keep alive.
check(
    "V235 the type ladder names one registered weight per role",
    "object MarbleWeightSpec" in files["marbleType"]
    and "const val BODY: Int = 400" in files["marbleType"]
    and "const val LABEL: Int = 500" in files["marbleType"]
    and "const val TITLE: Int = 600" in files["marbleType"]
    and "const val HEADLINE: Int = 700" in files["marbleType"]
    and "const val DISPLAY: Int = 800" in files["marbleType"]
    and "Font(R.font.vazirmatn_extrabold, FontWeight(MarbleWeightSpec.DISPLAY))"
    in files["marbleType"]
    and "rung(MarbleWeightSpec.DISPLAY)" in files["marbleType"]
    and all(
        (ROOT / f"app/src/main/res/font/{name}.ttf").is_file()
        for name in (
            "vazirmatn_regular",
            "vazirmatn_medium",
            "vazirmatn_semibold",
            "vazirmatn_bold",
            "vazirmatn_extrabold",
        )
    )
    and "class MarbleWeightLadderV235Test" in files["weightLadderTest"]
    and "fun theLadderClimbsOneRungPerRole()" in files["weightLadderTest"]
    and "fun everyRungHasARealBundledFace()" in files["weightLadderTest"],
)

check(
    "V235 the rule and the ladder are recorded and linked",
    "MARBLE_LATEST_VERSION_RULE_V235" in files["v235Doc"]
    and "MARBLE_WEIGHT_LADDER_V235" in files["v235Doc"]
    and "## ۴. جدول اجرا" in files["v235Doc"]
    and "## ۵. آنچه عمداً انجام نشد" in files["v235Doc"]
    and "LATEST_VERSION_RULE_AND_WEIGHT_LADDER_V235.md" in files["readme"]
    and "MARBLE_LATEST_VERSION_RULE_V235" in files["latestRule"]
    and "MARBLE_WEIGHT_LADDER_V235" in files["homeScreen"],
)

# ---------------------------------------------------------------------------
# MARBLE_NETWORK_COUNCIL_V236 — twelve specialists, one scan, one applied plan
# ---------------------------------------------------------------------------
# The request was one button that studies the network the phone is actually on and then writes the
# best settings it can justify. These invariants pin the five promises that make that safe: the
# judgement is pure, the seats own named knobs only, no forbidden surface is reachable, the plan is
# bounded, and the page/report/test/chapter all exist and are linked.

_v236_fields = set(
    re.findall(r"^        ([A-Z0-9_]+)\((?:[^)]*)\),?$", files["council"], re.M)
)
_v236_seats = set(
    re.findall(
        r'^        ([A-Z_]+)\("(?:[^"]*)", "(?:[^"]*)"\)[,;]?$',
        files["council"].split("enum class CouncilSeat", 1)[1].split("\n    }", 1)[0],
        re.M,
    )
)

check(
    "V236 the council is a pure judgement over twelve seated specialists",
    "MARBLE_NETWORK_COUNCIL_V236" in files["council"]
    and "object NetworkCouncil" in files["council"]
    and "enum class CouncilSeat" in files["council"]
    and len(_v236_seats) == 12
    and "fun deliberate(" in files["council"]
    and "fun measure(evidence: NetworkEvidence): Metrics" in files["council"]
    and "fun resolve(proposals: List<Proposal>): List<Proposal>" in files["council"]
    and "fun normalize(settings: AppSettings): AppSettings" in files["council"]
    # Pure means pure: no Android type and no socket in the judgement, which is exactly what makes
    # `NetworkCouncilV236Test` possible on a host JVM.
    and "import android." not in files["council"]
    and "java.net" not in files["council"]
    and "System.currentTimeMillis" not in files["council"],
)

check(
    "V236 every seat owns a named knob and the forbidden surfaces have no knob at all",
    len(_v236_fields) >= 30
    and "enum class TuningField(val label: String, val kind: FieldKind)" in files["council"]
    and "TuningField.FRAGMENT" in files["council"]
    and "TuningField.MUX" in files["council"]
    and "TuningField.ADDRESS_FAMILY" in files["council"]
    # Routing, split tunnelling, identity, certificate verification and the DNS fail-closed
    # posture are not reachable by a plan: there is no field to write them with.
    and not any(
        banned in _v236_fields
        for banned in (
            "ROUTING",
            "SPLIT_TUNNEL",
            "IDENTITY",
            "CERTIFICATE",
            "ROUTE_BLOCK",
            "SOCKS_PORT",
            "LOCAL_PROXY_PORT",
            "ALLOW_UNENCRYPTED",
        )
    )
    and "theCouncilNeverTouchesRoutingIdentityOrSplitTunnelling" in files["councilTest"],
)

check(
    "V236 the constitution is enforced in code, not prose",
    # measured evidence outranks the operator table
    "inconclusive" in files["council"]
    and "IranNetworkRegistry.byOrganisation" in files["council"]
    # a clean path never buys the heavy treatment
    and "FragmentStrategy.AUTO" in files["council"]
    # mux never lands on a route that cannot carry it
    and "muxSafe" in files["council"]
    and "muxSafe = CorePower.muxSafeFor(route)" in files["repo"]
    # IPv6 is preferred, never switched off, to hide a dead AAAA
    and 'TuningField.IPV6,\n            "true"' in files["council"]
    and "PREFER_IPV4" in files["council"]
    and len(re.findall(r"fun seat[A-Z][A-Za-z]*\(", files["council"])) == 12,
)

check(
    "V236 the scan measures the link, the operator, the path and the device",
    "MARBLE_NETWORK_COUNCIL_V236" in files["councilScanner"]
    and "object NetworkScanner" in files["councilScanner"]
    and "fun captureEnvironment(context: Context)" in files["councilScanner"]
    and "TelephonyManager" in files["councilScanner"]
    and "ConnectivityManager" in files["councilScanner"]
    and "currentThermalStatus" in files["councilScanner"]
    and "DnsWireCodec.buildQuery" in files["councilScanner"]
    and "MultiVectorReachability.probe(" in files["councilScanner"]
    and "fun probeQuic()" in files["councilScanner"]
    and "fun probeMtu()" in files["councilScanner"]
    and "fun probePorts()" in files["councilScanner"]
    and "fun probeLatency()" in files["councilScanner"]
    and "fun dialFamilies()" in files["councilScanner"]
    # No bulk download: the throughput figure is the platform's own estimate.
    and "HttpURLConnection" not in files["councilScanner"]
    and "throughputDownKbps = environment.linkDownKbps" in files["councilScanner"]
    # Honest MTU: an unmeasured rung is reported as unmeasured.
    and "if (largest == 0) return 0 to 0.0" in files["councilScanner"]
    and "ACCESS_WIFI_STATE" in files["manifest"],
)

check(
    "V236 the plan lands through updateSettings and the verdict survives a restart",
    "fun startNetworkCouncilScan()" in files["repo"]
    and "fun applyNetworkCouncilPlan(" in files["repo"]
    and "NetworkCouncil.deliberate(" in files["repo"]
    and "updateSettings(target.settings)" in files["repo"]
    and "if (councilAutoApply && plan.changes.isNotEmpty())" in files["repo"]
    and "fun loadCouncilReport(): CouncilReport?" in files["store"]
    and "fun saveCouncilReport(report: CouncilReport?)" in files["store"]
    and "fun councilAutoApply(): Boolean = prefs.getBoolean(\"networkCouncilAutoApply\", true)"
    in files["store"]
    # AppSettings is at the JVM's 255-parameter ceiling, so the switch must not live there: a
    # 255th property makes `copy` unloadable and every test that touches AppSettings fails with
    # ClassFormatError. The preference is asserted to stay out of the settings model.
    and "networkCouncilAutoApply" not in files["models"]
    and "MARBLE_NETWORK_COUNCIL_V236" in files["councilReport"]
    # The report is not settings: a restore must not resurrect an old network.
    and "networkCouncilReport" not in files["store"].split("fun createBackup", 1)[1].split(
        "fun loadProfiles", 1
    )[0],
)

check(
    "V236 the page is reachable from Settings and speaks Persian",
    "SettingsDestination.NETWORK_COUNCIL" in files["settingsScreen"]
    and "SettingsNetworkCouncilPage(" in files["settingsScreen"]
    and "fun SettingsNetworkCouncilPage(" in files["councilPage"]
    and "NetworkCouncil.CouncilSeat.entries.forEachIndexed" in files["councilPage"]
    and "plan.changes.forEachIndexed" in files["councilPage"]
    and "repo.startNetworkCouncilScan()" in files["councilPage"]
    and "repo.applyNetworkCouncilPlan()" in files["councilPage"]
    and "Network Council Scanner" in files["persianLexicon"]
    and "اسکنر شورای شبکه" in files["persianLexicon"]
    and "دوازده کرسی شورا" in files["persianLexicon"],
)

check(
    "V236 the chapter, the tests and the README record the pass",
    "MARBLE_NETWORK_COUNCIL_V236" in files["councilDoc"]
    and "## ۱. ترکیب شورا" in files["councilDoc"]
    and "## ۳. قانون اساسی شورا" in files["councilDoc"]
    and "## ۵. جدول اجرا" in files["councilDoc"]
    and "## ۶. آنچه عمداً انجام نشد" in files["councilDoc"]
    and "NETWORK_COUNCIL_SCANNER_V236.md" in files["readme"]
    and "class NetworkCouncilV236Test" in files["councilTest"]
    and "fun anInjectedResetBuysFullFragmentationAndPadding()" in files["councilTest"]
    and "fun theOperatorTableMayAdviseButNeverOverrulesACompletedHandshake()" in files["councilTest"]
    and "fun everyAppliedValueIsBoundedToWhatTheCoresAccept()" in files["councilTest"]
    and "fun theSavedVerdictRoundTripsThroughItsJsonForm()" in files["councilTest"]
    and "fun theCouncilNeverTouchesRoutingIdentityOrSplitTunnelling()" in files["councilTest"],
)


# ---------------------------------------------------------------------------
# MARBLE_EXPRESSIVE_SHELL_V241 — one decision per screen, surfaces over outlines
# ---------------------------------------------------------------------------
#
# The audit named five failures: five controls for one action on Home, a pink field behind the
# server list, a settings page built out of rounded rectangles and grey lines, a FAB sitting on
# the last row, and four dead strings where a traffic graph belongs. These invariants pin the
# answer to each one, plus the three things the answer is built on (the pure model, its test and
# the chapter), so a later branch cannot quietly re-add the clutter.

check(
    "V241 Home has one connect control and names its mode",
    "MarbleConnectPill(" in files["homeScreen"]
    and "MarbleModeMenuChip(" in files["homeScreen"]
    and "connectModeChipOf(settings.connectionMode)" in files["homeScreen"]
    and "ConnectModeChip.ordered" not in files["homeScreen"]
    and "MarbleSlideConnectBar(" not in files["homeScreen"]
    and "ConnectDeckSection(" not in files["homeScreen"]
    and "splitButton" not in files["homeScreen"].lower()
    and "MarbleConnectPill(" in files["shellUi"]
    and "fun MarbleModeMenuChip(" in files["shellUi"]
    and "val pressScale by animateFloatAsState(" in files["shellUi"]
    and "MarbleSpec.PRESSED_SCALE" in files["shellUi"],
)

check(
    "V241 surfaces carry tone, not outlines, and rows are separated by air",
    # MARBLE_ONE_LANGUAGE_V281 — the kit card resolves its border once and hands the same
    # BorderStroke to both overloads, so the pin reads the resolution, not the argument slot.
    "borderColor?.let { BorderStroke(1.dp, it) }" in files["marbleComponents"]
    and "BorderStroke(1.dp, borderColor ?: colors.outlineVariant)" not in files["marbleComponents"]
    and "height(MarbleSpec.ROW_GAP_DP.dp)" in files["marbleComponents"]
    and "HorizontalDivider(" not in files["marbleComponents"]
    and "const val DIVIDER_THICKNESS_DP: Int = 1" in files["marbleTheme"]
    and "const val CARD_CORNER_DP: Int = 24" in files["marbleTheme"]
    and "const val GROUP_CORNER_DP: Int = 32" in files["marbleTheme"]
    and "RoundedCornerShape(MarbleSpec.CARD_CORNER_DP.dp)" in files["shellShape"],
)

check(
    "V241 server rows report health as a calm capsule and delete by swipe",
    "MarbleHealthPill(" in files["shellUi"]
    and "serverHealthOf(result.latencyMs, result.success > 0)" in files["serversScreen"]
    and "background(colors.errorContainer)" not in files["serversScreen"]
    and "onSwipeDelete()" in files["serversScreen"]
    and "HapticFeedbackType.LongPress" in files["serversScreen"]
    and "fun ServerHealth.fromId" not in files["serversScreen"]
    and "fun MarbleHealthPill(" in files["shellUi"]
    and "fun MarbleHealthDot(" in files["shellUi"]
    and "ServerHealth.SLOW_LINE_MS" in files["shellModel"],
)

check(
    "V241 the ping question is a chip row and the graph is live",
    '"Lowest ping"' in files["serversScreen"]
    and '"Best score"' in files["serversScreen"]
    and "NodeSortMode.PING" in files["serversScreen"]
    and "NodeSortMode.SCORE" in files["serversScreen"]
    and "MarbleTrafficSparkline(" in files["homeScreen"]
    and "fun MarbleTrafficSparkline(" in files["shellUi"]
    and "class TrafficTimeline(" in files["shellModel"]
    and "fun sparklinePoints(" in files["shellModel"]
    and "fun sparklineAreaPoints(" in files["shellModel"]
    and "TrafficTimeline.DEFAULT_CAPACITY" in files["shellUi"]
    and "var lens by remember { mutableStateOf(TrafficLens.BOTH) }" in files["shellUi"],
)

check(
    "V241 the core log is one tap away, not five, and reads only its tail",
    "QuickLogsSheet(" in files["homeScreen"]
    and "fun QuickLogsSheet(" in files["shellUi"]
    and "fun readCoreLogTail()" in files["repo"]
    and "RuntimeDiagnostics(context).coreLogTail(xray.logFile)" in files["repo"]
    and "fun coreLogTail(file: File, maxBytes: Int = QUICK_LOG_TAIL_BYTES): String" in
    files["diag"]
    and "fun quickLogLines(" in files["shellModel"]
    and "fun classifyLogLine(" in files["shellModel"]
    and ".bundle(" not in files["shellUi"],
)

check(
    "V241 the tuning knobs are behind three named presets",
    "enum class SmartPreset(" in files["shellModel"]
    and "fun apply(settings: AppSettings): AppSettings" in files["shellModel"]
    and "fun matchSmartPreset(settings: AppSettings): SmartPreset?" in files["shellModel"]
    and "SmartPreset.ordered" in files["shellUi"]
    and "SmartPresetStrip(" in files["homeScreen"]
    and "SettingsDestination.SMART_PRESETS" in files["settingsScreen"]
    and "SettingsSmartPresetsPage(" in files["settingsScreen"]
    and "repo.updateSettings(preset.apply(repo.settings))" in files["settingsScreen"],
)

check(
    "V241 the dock floats with no hairline and leaves while the page moves",
    # MARBLE_MAP_MOTION_V249 — the dock still leaves vertically by exactly its own height while the
    # page scrolls, which is what this pin is about; what changed is the tempo. It now travels on the
    # app's own curve (the same one the tab map and the ticker use) instead of the framework default,
    # so the pin names the spec as well and a future edit cannot quietly drop one of the two halves.
    "slideOutVertically(targetOffsetY = { height -> height }, animationSpec = motion.panSpec(MARBLE_CHROME_FLIGHT_MS))"
    in files["marbleApp"]
    and "visible = !contentScrolling" in files["marbleApp"]
    and "onContentScrollChanged = reportScroll" in files["marbleApp"]
    and "HorizontalDivider(thickness = 0.75.dp" not in files["marbleApp"]
    and "colors.outlineVariant, barShape" not in files["marbleApp"]
    and "onContentScrollChanged(listState.isScrollInProgress)" in files["serversScreen"]
    and "AnimatedVisibility(" in files["serversScreen"]
    and "MarbleTheme.bottomClearance + 12.dp" in files["serversScreen"],
)

check(
    "V241 display titles collapse while the page scrolls under them",
    "collapseFractionOf(" in files["homeScreen"]
    and "collapseFractionOf(" in files["serversScreen"]
    and "collapseFractionOf(" in files["settingsScreen"]
    and "fun collapseFractionOf(" in files["marbleComponents"]
    and "fun headerCollapseFraction(" in files["shellModel"]
    and "lerp(expanded.fontSize, collapsed.fontSize, fraction)" in files["marbleComponents"]
    and "1f - fraction" in files["marbleComponents"],
)

check(
    "V241 the model, the test, the chapter and the README all record the pass",
    "MARBLE_EXPRESSIVE_SHELL_V241" in files["shellModel"]
    and "MARBLE_EXPRESSIVE_SHELL_V241" in files["shellUi"]
    and "class ExpressiveShellV241Test" in files["shellTest"]
    and "fun thePolylineStartsAtTheLeftEdgeAndEndsAtTheRightOneWithYInverted()" in files["shellTest"]
    and "fun aPresetMovesOnlyTheKnobsItNames()" in files["shellTest"]
    and "fun theLogTailLosesItsHalfLineInsteadOfShowingItAsTruth()" in files["shellTest"]
    and "MARBLE_EXPRESSIVE_SHELL_V241" in files["shellDoc"]
    and "## ۱. یک کنترل، یک تصمیم" in files["shellDoc"]
    and "## ۵. جدول اجرا" in files["shellDoc"]
    and "## ۶. آنچه عمداً انجام نشد" in files["shellDoc"]
    and "EXPRESSIVE_SHELL_V241.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_CONNECT_PILL_CRASH_V242 / SERVER_ROW_ORDER_V242
# ---------------------------------------------------------------------------
check(
    "V242 connect-pill padding can never receive a spring overshoot",
    "object ConnectPillMotion" in files["shellModel"]
    and "fun insetDp(raw: Float): Float" in files["shellModel"]
    and "raw.isFinite()" in files["shellModel"]
    and "raw.coerceIn(0f, RESTING_INSET_DP)" in files["shellModel"]
    and "ConnectPillMotion.RESTING_INSET_DP.dp" in files["shellUi"]
    and "animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),\n        label = \"connectPillInset\"" in files["shellUi"]
    and "ConnectPillMotion.insetDp(inset.value)" in files["shellUi"]
    and "class ConnectPillMotionV242Test" in read("app/src/test/java/com/marbleng/app/model/ConnectPillMotionV242Test.kt")
    and "class ConnectPillCrashV242Test" in read("app/src/test/java/com/marbleng/app/ui/ConnectPillCrashV242Test.kt"),
)

check(
    "V242 server rows reserve their columns, key their swipe state and speak RTL",
    "internal fun ServerRowContent(" in files["serversScreen"]
    # MARBLE_POLISH_V282 — the reserved 88dp was typed into the row and separately declared in the
    # deck; the row reads the deck now, and the pin follows the single source of truth.
    and "ServersDeck.PING_COLUMN_WIDTH_DP.dp" in files["serversScreen"]
    and ".size(48.dp)" in files["serversScreen"]
    and "key(profile.id)" in files["serversScreen"]
    and "LaunchedEffect(pendingDelete, profile.id)" in files["serversScreen"]
    and "contentAlignment = Alignment.CenterEnd" in files["serversScreen"]
    and "\\u2068${profile.host}\\u2069" in files["serversScreen"]
    and "scrollable = true" in files["serversScreen"]
    and "scrollable: Boolean = false" in files["marbleComponents"]
    and "class ServerRowLayoutV242Test" in read("app/src/test/java/com/marbleng/app/ui/ServerRowLayoutV242Test.kt")
    and "Server actions" in files["persianLexicon"],
)

check(
    "V242 release keeps an R8 mapping artifact and the crash chapter",
    "Upload R8 mapping" in files["buildWorkflow"]
    and "app/build/outputs/mapping/release/mapping.txt" in files["buildWorkflow"]
    and "CRASH_AND_SERVER_ROWS_V242.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_SERVERS_DECK_V243
# ---------------------------------------------------------------------------
check(
    "V243 the Servers page is a list of servers, not four rows of chrome",
    "object ServersDeck" in files["serversDeck"]
    and "fun showsGroupHeaders(" in files["serversDeck"]
    and "fun showsFilterStrip(" in files["serversDeck"]
    and "enum class PingReadout(" in files["serversDeck"]
    and "fun pingReadout(" in files["serversDeck"]
    and "fun pingBars(" in files["serversDeck"]
    and "fun transportLine(" in files["serversDeck"]
    and "object ServersSelection" in files["serversDeck"]
    and "object ServersUndo" in files["serversDeck"]
    and "fun activeFilterChips(" in files["serversDeck"]
    and "ServersDeck.showsGroupHeaders(" in files["serversScreen"]
    and "ServersDeck.showsFilterStrip(" in files["serversScreen"]
    and "ServersDeck.FAB_CLEARANCE_DP" in files["serversScreen"]
    and "trailingCount = " not in files["serversScreen"],
)

check(
    "V243 one search line, a filter sheet and a pinned active route",
    "fun ServersFilterSheet(" in files["serversScreen"]
    and "fun ActiveServerCard(" in files["serversScreen"]
    and "fun ServerPingCell(" in files["serversScreen"]
    and "fun PingBars(" in files["serversScreen"]
    # MARBLE_SERVERS_SELECTOR_V282 — the waiting state is drawn *inside* the same fixed capsule a
    # measured reading uses (so the column cannot twitch as a sweep walks the list), which retired
    # the separate pill-shaped `PingSkeleton`. The rule V243 defended — one reserved ping cell, one
    # level meter, one search line — is unchanged; a second waiting shape would have broken it.
    and "fun PingSkeleton(" not in files["serversScreen"]
    and "MarbleSkeleton(" in files["serversScreen"]
    and "MarbleIconButton(" in files["serversScreen"]
    and "MarbleHealthPill(" not in files["serversScreen"].split("private fun ActiveServerCard(", 1)[1].split("/** The multi-select roster", 1)[0]
    and "repo.stopVpn()" in files["serversScreen"]
    and "text = trx(\"Add\")" in files["serversScreen"],
)

check(
    "V243 groups collapse behind one overflow action",
    "fun ServerGroupHeader(" in files["serversScreen"]
    and "DropdownMenu(" in files["serversScreen"]
    and "DropdownMenuItem(" in files["serversScreen"]
    and "openGroupMenu" in files["serversScreen"]
    and "collapsedGroups" in files["serversScreen"],
)

check(
    "V243 delete is a gesture with an undo, never a label on the card",
    "fun scheduleRemoval(" in files["serversScreen"]
    and "ServersUndo.schedule(" in files["serversScreen"]
    and "actionLabel = undoLabel" in files["serversScreen"]
    and "SnackbarResult.ActionPerformed" in files["serversScreen"]
    and "ServersUndo.hiddenIds(" in files["serversScreen"]
    and "combinedClickable(" in files["serversScreen"]
    and "SelectionBar(" in files["serversScreen"]
    and "ServersSelection.toggle(" in files["serversScreen"]
    and "class ServersDeckV243Test" in files["serversDeckTest"]
    and "fun aPingIsRankedInFourLevelsWithTheAgreedLines()" in files["serversDeckTest"]
    and "fun aDeletedRowLeavesThePageButNotTheLibraryUntilTheWindowEnds()" in files["serversDeckTest"]
    and "fun theCompactRowKeepsTheAddressOutAndTheDeleteOffTheFace()" in files["serverRowTest"],
)

check(
    "V243 the Persian voice covers the new deck copy",
    "\"Undo\" to \"" in files["persianLexicon"]
    and "\"Active server\" to \"" in files["persianLexicon"]
    and "\"Select all\" to \"" in files["persianLexicon"]
    and "\"Ping selected\" to \"" in files["persianLexicon"]
    and "\"This group\" to \"" in files["persianLexicon"]
    and "MARBLE_SERVERS_DECK_V243" in files["persianLexicon"],
)

check(
    "V243 the chapter, the README and the test all record the pass",
    "MARBLE_SERVERS_DECK_V243" in files["serversScreen"]
    and "MARBLE_SERVERS_DECK_V243" in files["serversDeck"]
    and "SERVERS_DECK_V243.md" in files["readme"]
    and "## ۱. چرا این صفحه پر بود از چیزهایی که سرور نبودند" in files["serversDeckDoc"]
    and "## ۶. جدول اجرا" in files["serversDeckDoc"]
    and "## ۷. آنچه عمداً انجام نشد" in files["serversDeckDoc"],
)

# ---------------------------------------------------------------------------
# MARBLE_SERVERS_ATLAS_V244
# ---------------------------------------------------------------------------
check(
    "V244 the atlas model is pure, named and complete",
    "object ServersAtlas" in files["serversAtlas"]
    and "fun flagCluster(" in files["serversAtlas"]
    and "fun usageFraction(" in files["serversAtlas"]
    and "fun rowSubtitle(" in files["serversAtlas"]
    and "fun libraryCards(" in files["serversAtlas"]
    and "data class ServersLibraryCard(" in files["serversAtlas"]
    and "ROW_FIXED_WIDTH_DP" in files["serversAtlas"]
    and "LIBRARY_CARD_WIDTH_DP" in files["serversAtlas"]
    and "MARBLE_SERVERS_ATLAS_V244" in files["serversAtlas"]
    and "class ServersAtlasV244Test" in files["serversAtlasTest"]
    and "fun aFlagClusterIsUniqueFrequencyOrderedAndCapped()" in files["serversAtlasTest"]
    and "fun theRowBudgetLeavesRoomForTheNameOnANarrowPhone()" in files["serversAtlasTest"],
)

# MARBLE_SERVERS_DECLUTTER_V256 — the V244 rail is retired, deliberately.
#
# V244 put a horizontal rail of source cards above the list because "which library am I looking at"
# had been three taps away. It answered that question, and it cost about a third of a phone viewport
# on every visit — for a list that already names its groups in headers. V256 removed the rail and
# kept the *sheet*: a library is chosen in exactly one place, the sources sheet reached from the
# header, and the slot the rail occupied is one circular Auto-Select. This invariant moved with the
# design — it asserts that the management path survived the removal, not the widget that used to be
# the way in.
check(
    "V256 a library is chosen in the sources sheet, and the page above the list is servers",
    "ServersLibrarySheet(" in files["serversScreen"]
    and "ServersLibraryRail(" not in files["serversScreen"]
    and "LibraryCardTile(" not in files["serversScreen"]
    and "val sourceCards = libraryCards(" in files["serversScreen"]
    and "repo.selectLibrarySource(" in files["serversScreen"]
    # MARBLE_ONE_SOURCE_SELECTOR_V285 — the door to that sheet is inside the one selector row, so
    # the header keeps only Add. The rule (a library is chosen in one place) is unchanged; only the
    # widget that opens management moved.
    and 'testTag("servers-source-manage")' in files["serversScreen"]
    and "onManage = { librarySheetOpen = true }" in files["serversScreen"]
    # MARBLE_SERVERS_SELECTOR_V282 — the sheet is a *selector* now (a choice strip plus one detail
    # card), and Auto-Select moved from a lone circular target beside the search field to the
    # long-press of the labelled Test-all pill. The rule this invariant defends is unchanged: a
    # library is chosen in exactly one place, and the page above the list is servers. The old circle
    # is named as *retired* so a later pass cannot bring a third sweep control back.
    and "ServerAutoSelectButton(" not in files["serversScreen"]
    and "internal fun ServersTestPill(" in files["serversScreen"]
    and "onAutoSelect = {" in files["serversScreen"]
    and "repo.testSource(repo.librarySourceFilter)" in files["serversScreen"]
    and "ServerActionBubble(" in files["serversScreen"],
)

check(
    "V244 every row wears the measured flag and the sweep reports itself",
    "ServerFlagTile(" in files["serversScreen"]
    and "drawCountryFlag(code!!)" in files["serversScreen"]
    and "CountryFlagSupported(code)" in files["serversScreen"]
    and "CountryFlagCircle(" in files["serversScreen"]
    and "ServersAtlas.rowSubtitle(" in files["serversScreen"]
    and "repo.ensureServerLocations()" in files["serversScreen"]
    and "repo.ensureServerLocations(force = true)" in files["serversScreen"]
    and "serverLocationSummary()" in files["serversScreen"]
    and "Scanning flags" in files["serversScreen"]
    and "Scan flags" in files["serversScreen"],
)

check(
    "V244 there is one add affordance and nothing floats over the last row",
    "AddServerPill(" in files["serversScreen"]
    and 'text = trx("Add")' in files["serversScreen"]
    and "shadow(12.dp, CircleShape)" not in files["serversScreen"]
    and "padding(end = 20.dp, bottom = MarbleTheme.bottomClearance + 12.dp)"
    not in files["serversScreen"]
    and "ServersDeck.FAB_CLEARANCE_DP" in files["serversScreen"]
    and "MarbleTheme.bottomClearance + 12.dp" in files["serversScreen"],
)

check(
    "V244 the roster floats at the bottom and the sheet only filters",
    "align(Alignment.BottomCenter)" in files["serversScreen"]
    and "slideInVertically(initialOffsetY = { it })" in files["serversScreen"]
    and 'MarbleSectionHeader(title = trx("This group"))' not in files["serversScreen"]
    and "Latency ceiling" in files["serversScreen"]
    and "MarbleHealthPill(" not in files["serversScreen"].split("private fun ActiveServerCard(", 1)[1].split("/** The multi-select roster", 1)[0]
    and "fun ActiveServerCard(" in files["serversScreen"]
    and "fun ServerGroupHeader(" in files["serversScreen"],
)

check(
    "V244 the council chapter, the code and the README all record the pass",
    "MARBLE_SERVERS_ATLAS_V244" in files["serversScreen"]
    and "SERVERS_ATLAS_V244.md" in files["readme"]
    and "## ۱. ترکیب شورا" in files["serversAtlasDoc"]
    and "## ۲. نقد عنصر به عنصر، از کوچک‌ترین به بزرگ‌ترین" in files["serversAtlasDoc"]
    and "## ۳. بازطراحی: اطلسِ سرورها" in files["serversAtlasDoc"]
    and "## ۴. جدول اجرا" in files["serversAtlasDoc"]
    and "## ۵. آنچه عمداً انجام نشد" in files["serversAtlasDoc"]
    and "## ۶. تست‌ها" in files["serversAtlasDoc"]
    and '"Scan flags" to "' in files["persianLexicon"]
    and '"Manage sources" to "' in files["persianLexicon"],
)

# ---------------------------------------------------------------------------
# ---------------------------------------------------------------------------
# MARBLE_LIQUID_DOCK_V245 — the bottom bar is a floating glass pill with a lens
# MARBLE_CRYSTAL_LENS_V248 — the pill is now a two-pass crystal lens. The passive row is clipped
# *out* of the aperture and the magnified projection is clipped *into* it, so no base pixel
# survives under the glass and no blurred layer sits over the typography. The V245 material
# arithmetic and the V245 badge feed survive; the V247 renderer does not.
# ---------------------------------------------------------------------------

liquidGlassSurface = files["liquidDockUi"] + files["liquidGlassBar"] + files["marbleApp"]

check(
    "V245 the pill is a stadium, frosted, shadowed and inside the chrome budget",
    "MARBLE_LIQUID_DOCK_V245" in files["liquidDockModel"]
    and "MARBLE_LIQUID_DOCK_V245" in files["liquidDockUi"]
    and "const val CHROME_BUDGET_DP: Int = 112" in files["liquidDockModel"]
    and "const val GLASS_ALPHA: Float = 0.87f" in files["liquidDockModel"]
    and "const val BOTTOM_MARGIN_DP: Int = 12" in files["liquidDockModel"]
    and "fun cornerRadiusDp(size: DockSize): Float = barHeightDp(size) / 2f" in files["liquidDockModel"]
    and "fun allFit(): Boolean" in files["liquidDockModel"]
    and "CircleShape" in files["liquidGlassBar"]
    and "LiquidGlassLensSpec.CAPSULE_SHADOW_DP.dp" in files["liquidGlassBar"]
    and "LiquidGlassLensSpec.CAPSULE_RIM_WIDTH_DP.dp" in files["liquidGlassBar"]
    # The wash stays inside the requested 0.85–0.90 band and the budget is really checked.
    and "fun fitsChrome(size: DockSize): Boolean = totalHeightDp(size) <= CHROME_BUDGET_DP"
    in files["liquidDockModel"],
)

check(
    "V248 the bar is crisp vector glass: nothing is blurred, rasterised or sampled from the page",
    # V245 sampled the page into a GraphicsLayer and blurred it with Modifier.blur. That layer was
    # exactly the milky wash this revision was rejected for, so the whole path must stay absent.
    "Modifier.blur" not in liquidGlassSurface
    and "blur(" not in files["liquidGlassBar"]
    and "drawLayer(" not in liquidGlassSurface
    and "rememberGraphicsLayer()" not in files["marbleApp"]
    and "android.graphics.RenderEffect" not in liquidGlassSurface
    and "RuntimeShader" not in liquidGlassSurface
    and "filterQuality" not in liquidGlassSurface
    and "ImageBitmap" not in liquidGlassSurface
    # The material is drawn, not sampled; its core now follows light/dark/AMOLED.
    and "Brush.verticalGradient(" in files["liquidGlassBar"]
    and "glassLight.copy(alpha = coreAlpha)" in files["liquidGlassBar"]
    and "val glassLight = if (darkGlass) colors.primary else Color.White" in files["liquidGlassBar"]
    and "val coreAlpha = if (blackGlass) 0.06f else if (darkGlass) 0.10f else 0.12f" in files["liquidGlassBar"],
)

check(
    "V245 the lens is drawn, not composed",
    "fun magnification(distanceInSlots: Float): Float" in files["liquidDockModel"]
    and "const val LENS_MAGNIFICATION: Float = 0.30f" in files["liquidDockModel"]
    and "const val LENS_FALLOFF_SLOTS: Float = 0.85f" in files["liquidDockModel"]
    and "exp(-(scaled * scaled))" in files["liquidDockModel"]
    and "fun highlight(distanceInSlots: Float): Float" in files["liquidDockModel"]
    and "drawMarbleGlyph(" in files["liquidDockUi"]
    and "tint = item.accent ?: activeContent" in files["liquidGlassBar"]
    and "style = Stroke(width = lensRimPx)" in files["liquidGlassBar"]
    and "Brush.radialGradient(" in files["liquidGlassBar"]
    and "const val LENS_PRESS_GROWTH: Float = 0.13f" in files["liquidDockModel"],
)

check(
    "V245 the finger owns the lens and release is one spring",
    "detectHorizontalDragGestures(" in files["liquidGlassBar"]
    and "onHorizontalDrag = { change, dragAmount ->" in files["liquidGlassBar"]
    and "tracker.calculateVelocity().x" in files["liquidGlassBar"]
    and "HapticFeedbackType.TextHandleMove" in files["liquidGlassBar"]
    and "heldLensPx = clamped(current + dragAmount)" in files["liquidGlassBar"]
    and "lensX.snapTo(clamped(released))" in files["liquidGlassBar"]
    and "lensX.animateTo(" in files["liquidGlassBar"]
    and "dampingRatio = LiquidGlassLensSpec.SNAP_DAMPING_RATIO" in files["liquidGlassBar"]
    and "stiffness = Spring.StiffnessMediumLow" in files["liquidGlassBar"]
    # The drag pixel is only ever read in the draw phase, which is the frame-rate promise.
    and "val currentLensPx: () -> Float" in files["liquidGlassBar"]
    and "val cx = currentLensPx()" in files["liquidGlassBar"],
)

check(
    "V245 the red counter is capped, honest and drawn on the glass",
    "fun badgeLabel(count: Int): String" in files["liquidDockModel"]
    and "const val BADGE_MAX_COUNT: Int = 9" in files["liquidDockModel"]
    and "object LiquidDockNotices" in files["liquidDockModel"]
    and "LiquidDockNotices.count(" in files["marbleApp"]
    and "repo.availableUpdate != null" in files["marbleApp"]
    and ".background(badgeContainer)" in files["liquidGlassBar"]
    and "faDigits(LiquidDockSpec.badgeLabel(count))" in files["liquidDockUi"]
    and "MarbleDockTab(" in files["marbleApp"],
)

check(
    "V245 the model, the tests, the chapter and the README all record the pass",
    "class LiquidDockV245Test" in files["liquidDockTest"]
    and "fun theLensMagnifiesItsOwnTabAndLetsGoOfItsNeighbours()" in files["liquidDockTest"]
    and "fun aDragAcrossTheWholeRowVisitsEveryTabExactlyOnce()" in files["liquidDockTest"]
    and "class MarbleLiquidDockV245Test" in files["liquidDockUiTest"]
    and "fun aTapPublishesTheTabItLandedOn()" in files["liquidDockUiTest"]
    and "## ۱. بدنه: یک کپسول شیشه‌ای شناور" in files["liquidDockDoc"]
    and "## ۲. عدسی و اپتیک" in files["liquidDockDoc"]
    and "## ۴. جدول اجرا" in files["liquidDockDoc"]
    and "## ۵. آنچه عمداً انجام نشد" in files["liquidDockDoc"]
    and "LIQUID_DOCK_V245.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_CRYSTAL_LENS_V248 — a crystal lens over a dual-pass projection
# ---------------------------------------------------------------------------

check(
    "V248 the passive row and the projection are geometrically exclusive",
    "MARBLE_CRYSTAL_LENS_V248" in files["liquidGlassLens"]
    and "MARBLE_CRYSTAL_LENS_V248" in files["liquidGlassBar"]
    # Base pass: even-odd capsule minus the lens oval.
    and "fillType = PathFillType.EvenOdd" in files["liquidGlassBar"]
    and "addRect(Rect(0f, 0f, size.width, size.height))" in files["liquidGlassBar"]
    and "clipPath(outsideLens)" in files["liquidGlassBar"]
    # Projection pass: the lens oval, and only the lens oval.
    and "clipPath(aperture)" in files["liquidGlassBar"]
    and "this@drawWithContent.drawContent()" in files["liquidGlassBar"]
    and "addOval(" in files["liquidGlassBar"]
    and ".clearAndSetSemantics { }" in files["liquidGlassBar"]
    # The projection is a 1.30x vector scale about each slot's own centre.
    and "scale = LiquidGlassLensSpec.MAGNIFICATION" in files["liquidGlassBar"]
    and "scaleX = scale" in files["liquidGlassBar"]
    and "scaleY = scale" in files["liquidGlassBar"]
    and "TransformOrigin.Center" in files["liquidGlassBar"]
    and "const val MAGNIFICATION: Float = 1.3f" in files["liquidGlassLens"]
    and "const val MIN_MAGNIFICATION: Float = 1.28f" in files["liquidGlassLens"]
    and "const val MAX_MAGNIFICATION: Float = 1.32f" in files["liquidGlassLens"],
)

check(
    "V248 the container is 68/72dp around a 52dp lens and 22dp glyphs",
    "const val BAR_HEIGHT_DP: Float = 68f" in files["liquidGlassLens"]
    and "const val BAR_HEIGHT_TALL_DP: Float = 72f" in files["liquidGlassLens"]
    and "const val LENS_DIAMETER_DP: Float = 52f" in files["liquidGlassLens"]
    and "const val LENS_RADIUS_DP: Float = LENS_DIAMETER_DP / 2f" in files["liquidGlassLens"]
    and "const val ICON_SIZE_DP: Float = 22f" in files["liquidGlassLens"]
    and "const val LABEL_FONT_SP: Float = 11f" in files["liquidGlassLens"]
    and "fun breathingRoomDp(" in files["liquidGlassLens"]
    and "fun barHeightDp(size: DockSize): Int" in files["liquidGlassLens"]
    and "LiquidGlassLensSpec.barHeightDp(size).dp" in files["liquidDockUi"]
    and "fun everySanctionedHeightAndLabelCombinationKeepsTheRowOnScreen()"
    in files["liquidGlassBarTest"],
)

check(
    "V248 the lens centre obeys the brief's clamp in every path",
    "fun minLensCenterX(paddingStartPx: Float, lensWidthPx: Float): Float" in files["liquidGlassLens"]
    and "paddingStartPx + lensWidthPx / 2f" in files["liquidGlassLens"]
    and "fun maxLensCenterX(" in files["liquidGlassLens"]
    and "containerWidthPx - paddingEndPx - lensWidthPx / 2f" in files["liquidGlassLens"]
    and "return x.coerceIn(minX, maxX)" in files["liquidGlassLens"]
    and "fun clampLensCenterX(" in files["liquidGlassLens"]
    and "fun indexAt(" in files["liquidGlassLens"]
    and "val start = clamped(offset.x)" in files["liquidGlassBar"]
    and "heldLensPx = clamped(current + dragAmount)" in files["liquidGlassBar"]
    and "fun aClampedCentreStillReachesEveryTabAnchor()" in files["liquidGlassLensTest"],
)

check(
    "V248 velocity deformation and the release spring are the brief's numbers",
    "const val VELOCITY_STRETCH_WINDOW_PX: Float = 3000f" in files["liquidGlassLens"]
    and "const val MAX_STRETCH: Float = 0.25f" in files["liquidGlassLens"]
    and "const val VELOCITY_SQUASH_WINDOW_PX: Float = 6000f" in files["liquidGlassLens"]
    and "const val MAX_SQUASH: Float = 0.12f" in files["liquidGlassLens"]
    and "fun deformation(velocityPxPerSecond: Float): LensDeformation" in files["liquidGlassLens"]
    and "const val SNAP_DAMPING_RATIO: Float = 0.65f" in files["liquidGlassLens"]
    and "const val SNAP_STIFFNESS: Float = 400f" in files["liquidGlassLens"]
    and "VelocityTracker()" in files["liquidGlassBar"]
    and "LiquidGlassLensSpec.deformation(velocityX)" in files["liquidGlassBar"]
    and "scaleX = deformation.scaleX" in files["liquidGlassBar"]
    and "scaleY = deformation.scaleY" in files["liquidGlassBar"]
    and "dampingRatio = LiquidGlassLensSpec.SNAP_DAMPING_RATIO" in files["liquidGlassBar"]
    and "stiffness = Spring.StiffnessMediumLow" in files["liquidGlassBar"]
    and "HapticFeedbackType.TextHandleMove" in files["liquidGlassBar"]
    and "fun theDragStretchesAlongTheRowAndSquashesAgainstIt()" in files["liquidGlassLensTest"],
)

check(
    "V248 the crystal material is translucent, rimmed, caustic and shadowed",
    "const val CAPSULE_ALPHA: Float = 0.88f" in files["liquidGlassLens"]
    and "const val CAPSULE_SHADOW_DP: Int = 20" in files["liquidGlassLens"]
    and "const val CAPSULE_SHADOW_OFFSET_Y_DP: Float = 6f" in files["liquidGlassLens"]
    and "const val CAPSULE_SHADOW_ALPHA: Float = 0.07f" in files["liquidGlassLens"]
    and "const val CAPSULE_RIM_WIDTH_DP: Float = 1f" in files["liquidGlassLens"]
    and "const val LENS_CORE_ALPHA: Float = 0.12f" in files["liquidGlassLens"]
    and "const val LENS_RIM_WIDTH_DP: Float = 1.5f" in files["liquidGlassLens"]
    and "const val LENS_CAUSTIC_ALPHA: Float = 0.25f" in files["liquidGlassLens"]
    and "const val DROPLET_SHADOW_DP: Int = 8" in files["liquidGlassLens"]
    and "const val DROPLET_SHADOW_OFFSET_Y_DP: Float = 3f" in files["liquidGlassLens"]
    and "const val DROPLET_SHADOW_ALPHA: Float = 0.14f" in files["liquidGlassLens"]
    # The material is drawn: a gradient rim, a radial caustic, a real elevation shadow.
    and "Brush.linearGradient(" in files["liquidGlassBar"]
    and "Brush.radialGradient(" in files["liquidGlassBar"]
    and ".shadow(" in files["liquidGlassBar"]
    and "transformOrigin = TransformOrigin(currentLensPx() / width, 0.5f)"
    in files["liquidGlassBar"]
    and "fun theGlassValuesAreTheOnesTheBriefNamed()" in files["liquidGlassLensTest"],
)

check(
    "V248 the public contract, the adapter, the tests and the chapter are recorded",
    "items: List<NavigationTabItem>" in files["liquidGlassBar"]
    and "selectedIndex: Int" in files["liquidGlassBar"]
    and "onTabSelected: (Int) -> Unit" in files["liquidGlassBar"]
    and "modifier: Modifier = Modifier" in files["liquidGlassBar"]
    and "data class NavigationTabItem(" in files["liquidGlassBar"]
    and "LiquidGlassBottomBar(" in files["liquidDockUi"]
    and "NavigationTabItem(" in files["liquidDockUi"]
    and "Canvas(modifier = iconModifier)" in files["liquidDockUi"]
    and "tagPrefix = \"dock-tab-\"" in files["liquidDockUi"]
    and "badgeTagPrefix = \"dock-badge-\"" in files["liquidDockUi"]
    and "class LiquidGlassLensV248Test" in files["liquidGlassLensTest"]
    and "class LiquidGlassBottomBarV248Test" in files["liquidGlassBarTest"]
    and "fun theProjectionNeverBecomesASecondSetOfControls()" in files["liquidGlassBarTest"]
    and "## ۱. هندسه و تناسب" in files["liquidGlassDoc"]
    and "## ۲. خط لولهٔ دو-پاس" in files["liquidGlassDoc"]
    and "## ۴. سینماتیک و فیزیک" in files["liquidGlassDoc"]
    and "## ۵. چرا نسخهٔ V247 رد شد" in files["liquidGlassDoc"]
    and "LIQUID_GLASS_LENS_V248.md" in files["readme"],
)

# MARBLE_PLAIN_VOICE_V246 — the ghost text behind the ping, and Settings in plain words
# ---------------------------------------------------------------------------

v246_settings = "\n".join(
    files[key]
    for key in (
        "settingsScreen",
        "settingsConnection",
        "settingsRouting",
        "settingsTesting",
        "settingsAppearance",
        "settingsSystem",
        "councilPage",
    )
)

check(
    "V246 the destructive reveal is drawn only while the row is really being swiped",
    "object ServersRowSurface" in files["serversDeck"]
    and "const val REVEAL_FLOOR: Float = 0.02f" in files["serversDeck"]
    and "const val REVEAL_FULL: Float = 0.18f" in files["serversDeck"]
    and "fun revealAlpha(progress: Float): Float" in files["serversDeck"]
    and "ServersRowSurface.revealAlpha(dismissState.progress)" in files["serversScreen"]
    and "graphicsLayer { alpha = revealAlpha.value }" in files["serversScreen"]
    # The reveal must never be painted at rest again: the alpha is the only thing that shows it.
    and "background(colors.surfaceContainerHighest)" in files["serversScreen"]
    and "MARBLE_PLAIN_VOICE_V246" in files["serversDeck"],
)

check(
    "V246 Settings speaks plainly and the jargon is gone from the screens",
    "MARBLE_PLAIN_VOICE_V246" in files["plainVoice"]
    and "val JARGON: List<String>" in files["plainVoice"]
    and "val REWRITES: List<Rewrite>" in files["plainVoice"]
    and "fun isSimpler(before: String, after: String): Boolean" in files["plainVoice"]
    and "fun violations(): List<String>" in files["plainVoice"]
    and all(
        retired not in v246_settings
        for retired in (
            "Tunnel Datapath",
            "Proxy Core Engine",
            "Geo direct domestic separation",
            "Apply Recommended Prescription",
            "Auto-Apply Decisive Prescriptions",
            "Commission the council",
            "Why each seat ruled",
            "Settings the council would write",
            "Network Council Scanner",
            "Identity Guard & Locations",
            "Diagnostics, Logs & Bug Finder",
            "Detect DPI filtering",
            "Per-App Split Tunnel",
            "Last verdict",
            "Tap any row to configure",
            # MARBLE_SETTINGS_POSITION_V253 — the hub's filler hint is retired with the pass that
            # removed filler copy from Settings: the tiles speak for themselves now.
            "Tap a row to change it",
        )
    )
    and all(
        plain in v246_settings
        for plain in (
            "How you connect",
            "Tunnel path",
            "Iranian sites stay direct",
            "Apply what it suggests",
            "Run the check",
            "Network check",
            "Hide my real IP",
            "Fix & diagnose",
            "Which apps use the tunnel",
            "Only when you ask",
        )
    )
    and '"How you connect" to "چطور وصل می‌شی"' in files["persianLexicon"]
    and '"Pick a server for me" to "خودت یه سرور برام انتخاب کن"' in files["persianLexicon"]
    and '"Objected" to "مخالف بود"' in files["persianLexicon"],
)

# Some jargon never appears as a literal: it is an enum constant interpolated into a subtitle
# (`1.1.1.1 · FORCE_IPV4`, `On · LEAST_PING`, `Wi-Fi · DNS UseIPv4`). The literal audit cannot see
# those, so the pass mapped them in PlainVoice and the screens now interpolate a label.
v246_dynamic_templates = "\n".join(
    line
    for line in v246_settings.splitlines()
    if ".name}" in line or "dnsQueryStrategy}" in line
)
check(
    "V246 no constant is printed where a word should be",
    not v246_dynamic_templates
    and "val ADDRESS_FAMILY_LABELS: Map<String, String>" in files["plainVoice"]
    and "fun addressFamilyLabel(name: String): String" in files["plainVoice"]
    and "val DNS_STRATEGY_LABELS: Map<String, String>" in files["plainVoice"]
    and "fun dnsStrategyLabel(raw: String): String" in files["plainVoice"]
    and "PlainVoice.addressFamilyLabel(s.addressFamilyMode.name)" in files["settingsScreen"]
    and "PlainVoice.dnsStrategyLabel(plan.dnsQueryStrategy)" in files["settingsRouting"]
    and "AutoServerSelector.shortLabel(s.autoServerStrategyEnum)" in files["settingsScreen"]
    and '"IPv4 only" to "IPv4 only"' not in files["plainVoice"]
    and "\"FORCE_IPV4\" to \"IPv4 only\"" in files["plainVoice"]
    and "\"USEIP\" to \"IPv4 or IPv6\"" in files["plainVoice"]
    and '"IPv4 first" to "اول IPv4"' in files["persianLexicon"]
    and '"Least ping" to "کم‌ترین پینگ"' in files["persianLexicon"],
)

# The one-tap modes were the densest paragraph in Settings: a preset "bundling tuning knobs".
v246_presets = read("app/src/main/java/com/marbleng/app/model/ExpressiveShell.kt") + read(
    "app/src/main/java/com/marbleng/app/ui/MarbleExpressiveShell.kt"
)
check(
    "V246 the one-tap modes explain themselves in a sentence a person would say",
    "title = \"Blocked network\"" in v246_presets
    and "Full power and quicker connects. Made for games, not downloads." in v246_presets
    and "Built for speed: bigger buffers and smoother video." in v246_presets
    and "For strict filtering: Iran mode on, small packets and more retries." in v246_presets
    # The sentences, not the word "knobs": the KDoc above the page still explains the tuning.
    and "A preset bundles the tuning knobs behind a named decision." not in files["settingsScreen"]
    and "One tap bundles the tuning knobs" not in v246_presets
    and "turbo power" not in (v246_presets + files["settingsScreen"]).lower()
    and "Pick a mode and the app tunes itself." in files["settingsScreen"]
    and "One tap, and the app tunes itself" in v246_presets
    and '"One-tap modes" to "حالت‌های تک‌ضربه‌ای"' in files["persianLexicon"]
    and '"Blocked network" to "شبکه بسته"' in files["persianLexicon"],
)

# The third V246 bug was not a word at all: the Persian digit shaper iterated the StringBuilder it
# was writing into, so every number in a Persian screen came out blank (no ping, no counter, no
# badge). A blank is not a translation, and it is the kind of thing only a test can hold.
v246_formatters = read("app/src/main/java/com/marbleng/app/ui/UiFormatters.kt")
check(
    "V246 Persian numbers are shaped from the string, not from the builder",
    "fun String.toFaDigits(): String = buildString(length) {" in v246_formatters
    and "this@toFaDigits.forEach { c ->" in v246_formatters
    and "MARBLE_PLAIN_VOICE_V246" in v246_formatters
    and "fun persianNumbersAreNotBlank()" in files["plainVoiceTest"]
    and "com.marbleng.app.ui.toFaDigits" in files["plainVoiceTest"],
)

check(
    "V246 the chapter, the README and the tests record the pass",
    "class PlainVoiceV246Test" in files["plainVoiceTest"]
    and "fun everyShippedRewriteIsActuallySimpler()" in files["plainVoiceTest"]
    and "fun theRevealIsInvisibleAtRestAndFullAfterAFifthOfTheSwipe()" in files["plainVoiceTest"]
    and "class PlainVoiceV246Test" in files["plainVoiceTest"]
    and "## ۱. متنی که پشت پینگ دیده می‌شد" in files["plainVoiceDoc"]
    and "## ۲. چرا متن تنظیمات سخت بود" in files["plainVoiceDoc"]
    and "## ۴. جدول اجرا" in files["plainVoiceDoc"]
    and "## ۵. آنچه عمداً انجام نشد" in files["plainVoiceDoc"]
    and "PLAIN_VOICE_V246.md" in files["readme"],
)

# -------------------------------------------------------------------------------------------------
# MARBLE_V249 — seven asks from one report: two words, one studio in the shade, one rolling clock,
# motion that behaves like a map, and a Home the user arranges.
#
# The through-line of all seven is the same one this script already enforces elsewhere: a rule that
# decides what the user sees lives in `model` or `core`, is pure, and is pinned by a host-JVM test —
# so the four new rule files here are asserted *as rules*, not as pixels.
# -------------------------------------------------------------------------------------------------

v249_orthography = read("app/src/main/java/com/marbleng/app/model/PersianOrthography.kt")
v249_orthography_test = read(
    "app/src/test/java/com/marbleng/app/model/PersianOrthographyV249Test.kt"
)
v249_normalizer = read("tools/persian-normalize.py")

check(
    "V249 Persian spelling is one rule, and every translated string passes through it",
    "object PersianOrthography" in v249_orthography
    and "MARBLE_PERSIAN_JOIN_V249" in v249_orthography
    # The separator is a half-space: glued is wrong, and a full space breaks the plural onto the
    # next line at the end of one.
    and "const val HALF_SPACE: Char = '\\u200C'" in v249_orthography
    and "fun normalize(" in v249_orthography
    and "internal fun faTranslate(text: String): String = "
    "PersianOrthography.normalize(faTranslateRaw(text))" in files["persianLexicon"]
    # The shade is Persian too, and it does not go through the dictionary.
    and "PersianOrthography.normalize(translateRaw(text))" in files["notificationCopy"]
    # The build-time twin sweeps the literals themselves, and skips only the two files that carry
    # the wrong spelling on purpose.
    and 'TARGETS = ("app/src/**/*.kt", "app/src/**/*.xml")' in v249_normalizer
    and "model/PersianOrthography.kt" in v249_normalizer
    and "model/PersianOrthographyV249Test.kt" in v249_normalizer,
)

check(
    "V249 the orthography rule owns its exceptions and nothing glued survived the sweep",
    all(word in v249_orthography for word in ("همیشه", "تنهایی", "نهایی", "گیتهاب", "شما"))
    and "NEVER" in v249_orthography
    # The dictionary itself is the largest Persian surface in the app: not one glued plural in it.
    and "نسخهها" not in files["persianLexicon"]
    and "برنامههای" not in files["persianLexicon"]
    and "class PersianOrthographyV249Test" in v249_orthography_test
    and "fun normalizeIsIdempotentAndAllocatesNothingWhenTheCopyIsAlreadyRight()"
    in v249_orthography_test
    and "fun wordsThatOnlyLookLikePluralsAreNeverSplit()" in v249_orthography_test
    and "fun everyPersianValueTheDictionaryShipsIsAlreadyNormalized()" in v249_orthography_test
    and "fun theRuntimeTranslationPathObeysTheSameRule()" in v249_orthography_test
    and "fun theNotificationShadeObeysTheSameRule()" in v249_orthography_test,
)

check(
    "V249 a selected server row no longer says the word delete",
    "fun revealComposed(progress: Float): Boolean =" in files["serversDeck"]
    and "MARBLE_CLEAN_ROW_V249" in files["serversDeck"]
    and "ServersRowSurface.revealComposed(dismissState.progress)" in files["serversScreen"]
    # Absent, not merely transparent: a layer at alpha zero is still a layer, and a selected row is
    # translucent, so anything drawn in it shows through.
    and "if (revealComposed.value) {" in files["serversScreen"]
    and 'text = trx("Delete")' not in files["serversScreen"]
    # The word is still spoken, and the row is no longer a window onto what sits behind it.
    and "semantics { contentDescription = revealDescription }" in files["serversScreen"]
    # One opaque tonal fill replaces the old base-plus-wash stack; selected rows are no longer
    # translucent windows onto a second card beneath them.
    and "// One opaque tonal surface per server row" in files["serversScreen"]
    and ".background(container)" in files["serversScreen"]
    # V246's reveal geometry is untouched: this removed a word, not a gesture.
    and "fun revealAlpha(progress: Float): Float" in files["serversDeck"]
    and "graphicsLayer { alpha = revealAlpha.value }" in files["serversScreen"],
)

v249_shade_test = read("app/src/test/java/com/marbleng/app/core/ShadeRouteStudioV249Test.kt")

check(
    "V249 the shade route control has two floors, a page and a measured ping column",
    "fun studio(input: StudioInput): StudioView" in files["routePicker"]
    and "enum class ShadeLevel" in files["routePicker"]
    and "MARBLE_SHADE_STUDIO_V249" in files["routePicker"]
    and "const val CONTROL_LEVEL" in files["routePicker"]
    and "fun pageCount(" in files["routePicker"]
    # A library that shrank between two taps resolves to the last page that exists.
    and "fun clampPage(" in files["routePicker"]
    and "const val DEFAULT_STUDIO_ROWS: Int = ShadeControlDefaults.ROWS" in files["routePicker"]
    # The V238 list is still shipped and still selectable; the V249 studio survives *as a
    # library* (its pure rules and its own tests), but the shade itself is drawn by the V273 deck:
    # the studio added paging and a ping column and still let its chrome push servers off the item.
    and "fun build(input: Input): List<PickerRow>" in files["routePicker"]
    and "ShadePickerStyle.STUDIO -> ShadeDeck.view(" in files["notifier"]
    and "ShadePickerStyle.LIST -> NotificationRoutePicker.build(" in files["notifier"]
    # The ping column exists in *both* row layouts: the LTR and RTL id sets must stay equal.
    and "@+id/picker_meta" in files["pickerRowLayout"]
    and "@+id/picker_meta" in files["pickerRowLayoutRtl"]
    and "R.id.picker_meta" in files["shadeView"]
    and "class ShadeRouteStudioV249Test" in v249_shade_test
    and "fun `a library deeper than the budget is paged, never truncated`()" in v249_shade_test
    and "fun `a page that no longer exists resolves to the last real one`()" in v249_shade_test,
)

check(
    "V249 every shade control row reaches the service with its own verb and its own data URI",
    'const val ACTION_SHADE_CONTROL = "com.marbleng.SHADE_CONTROL"' in files["vpn"]
    and "EXTRA_SHADE_CONTROL" in files["vpn"]
    and "verb == NotificationRoutePicker.CONTROL_LEVEL -> repo.flipShadeRouteLevel()" in files["vpn"]
    and "verb == NotificationRoutePicker.CONTROL_NEXT -> repo.cycleShadeRoutePage()" in files["vpn"]
    and "verb == NotificationRoutePicker.CONTROL_PREVIOUS -> repo.stepShadeRoutePage(-1)" in files["vpn"]
    and "fun flipShadeRouteLevel()" in files["repo"]
    and "fun stepShadeRoutePage(delta: Int)" in files["repo"]
    and "fun shadeRouteItemCount(level: ShadeFloor)" in files["repo"]
    and "fun notificationShadePingLabels()" in files["repo"]
    and "marbleng://shade/" in files["notifier"]
    # Republishing the same state is what makes a tap inside the shade visible without the app.
    and "publishStatus(lastPublishedStatus)" in files["vpn"],
)

check(
    "V249 the shade's row budget has one spelling in the store, the page and the page counter",
    "object ShadeControlDefaults" in files["models"]
    and "val ROW_CHOICES: List<Int> = listOf(2, 4, 6, 8)" in files["models"]
    and "fun rowChoice(raw: Int): Int =" in files["models"]
    and "fun styleId(raw: String?): String =" in files["models"]
    and "val shadeControl: ShadeRouteControl = ShadeRouteControl()" in files["models"]
    and "val style: String = ShadeControlDefaults.STYLE_STUDIO" in files["models"]
    and "val showPing: Boolean = true" in files["models"]
    and "val rows: Int = ShadeControlDefaults.ROWS" in files["models"]
    # Both directions are normalized, and in one place: a hand-edited backup cannot desync the three
    # readers, because the store never normalizes anything itself.
    and "ShadeRouteControl.of(" in files["store"]
    and "style = ShadeControlDefaults.styleId(style)" in files["models"]
    and "rows = ShadeControlDefaults.rowChoice(rows)" in files["models"]
    and "s.shadeControl.picker" in files["store"]
    # The persisted keys did not move: grouping is a shape in memory, not a migration.
    and "\"notificationShadePicker\"" in files["store"]
    and "\"notificationShadeRows\"" in files["store"]
    and "ShadeControlDefaults.rowChoice(input.rowBudget)" in files["routePicker"]
    and 'item(key = "shade-route-control")' in files["settingsSystem"],
)

v249_ticker = read("app/src/main/java/com/marbleng/app/model/UptimeTicker.kt")
v249_ticker_ui = read("app/src/main/java/com/marbleng/app/ui/MarbleTicker.kt")
v249_ticker_test = read("app/src/test/java/com/marbleng/app/model/UptimeTickerV249Test.kt")

check(
    "V249 the uptime clock rolls its digits and never its Persian words",
    "object UptimeTicker" in v249_ticker
    and "MARBLE_LIVE_TICKER_V249" in v249_ticker
    and "const val ROLL_TRAVEL_FRACTION: Float = 0.85f" in v249_ticker
    and "fun rolling(" in v249_ticker
    and "fun reshaped(" in v249_ticker
    # Persian digits are `isDigit()` and still not `toIntOrNull()`-able: both alphabets are read.
    and "fun digitValue(" in v249_ticker
    and "fun MarbleRollingClock(" in v249_ticker_ui
    # A clock is read left to right in Persian too, and tabular figures stop it from shimmering.
    and "LocalLayoutDirection provides LayoutDirection.Ltr" in v249_ticker_ui
    and "tnum" in v249_ticker_ui
    # Eight animating characters are one sentence to a screen reader, not eight announcements.
    and "clearAndSetSemantics" in v249_ticker_ui
    and 'ticker: String = ""' in files["shellUi"]
    and "MarbleRollingClock(" in files["shellUi"]
    # MARBLE_HOME_HERO_V261 — the clock moved from the pill's argument into the hero's snapshot, so
    # the pinned pair is the same value in its new home: the snapshot is built from it, and the pill
    # still receives it unchanged.
    and "val ticker = if (connected) faDigits(uptime) else \"\"" in files["homeScreen"]
    and "val heroUptime = ticker" in files["homeScreen"]
    and "ticker = ticker" in files["homeScreen"]
    and "class UptimeTickerV249Test" in v249_ticker_test
    and "fun `only the digit that changed rolls`()" in v249_ticker_test
    and "fun `the separators never roll because their value never changes`()" in v249_ticker_test
    and "fun `a Persian reading is read as digits, not as unparseable text`()" in v249_ticker_test,
)

v249_map_motion = read("app/src/main/java/com/marbleng/app/model/MapMotion.kt")
v249_motion = read("app/src/main/java/com/marbleng/app/ui/theme/MarbleMotion.kt")
v249_map_test = read("app/src/test/java/com/marbleng/app/model/MapMotionV249Test.kt")

check(
    "V249 a tab change pans like a map and a detail page zooms",
    "object MapMotion" in v249_map_motion
    and "MARBLE_MAP_MOTION_V249" in v249_map_motion
    and "fun direction(" in v249_map_motion
    and "fun mirrored(" in v249_map_motion
    and "fun arrivingOffsetFraction(" in v249_map_motion
    # The sign is what makes it a pan: same-signed offsets are two pages trading places, which is a
    # slideshow. The departing page leaves the way the arriving one arrives.
    and "-direction.coerceIn(-1, 1) * DEPARTING_DRIFT_FRACTION" in v249_map_motion
    and "const val MAX_DURATION_MS: Int = 520" in v249_map_motion
    and "const val MIN_DURATION_MS: Int = 260" in v249_map_motion
    and 'label = "marbleTabMap"' in files["marbleApp"]
    and 'label = "marbleDetailZoom"' in files["marbleApp"]
    # The exit branch of an AnimatedContent must not read the source of truth that is already null.
    and "lastDetailProfile" in files["marbleApp"]
    and "detailProfile ?:" in files["marbleApp"]
    # Settings has one depth transition between its menu and its pages, not one per page.
    and 'label = "marbleSettingsDepth"' in files["settingsScreen"]
    and "private fun SettingsMenuPage(" in files["settingsScreen"]
    and "class MapMotionV249Test" in v249_map_test
    and "fun `the arriving page and the departing page travel in opposite directions`()"
    in v249_map_test
    and "fun `a right to left interface mirrors the pan`()" in v249_map_test
    and "fun `opening a detail page is a zoom, not a pan`()" in v249_map_test,
)

check(
    "V249 one motion style serves the whole app, and the system setting still wins",
    "class MarbleMotionStyle" in v249_motion
    and "fun ProvideMarbleMotion(" in v249_motion
    and "fun marbleMotion()" in v249_motion
    and "const val MARBLE_CALM_MOTION_SCALE: Float = 0.6f" in v249_motion
    and "const val MARBLE_CHROME_FLIGHT_MS: Int = 320" in v249_motion
    # An AnimatedContent.transitionSpec is not a composable scope, so the specs are built by plain
    # generic extensions on a style that was captured in the body.
    and "fun <T> MarbleMotionStyle.panSpec(baseDurationMs: Int): FiniteAnimationSpec<T>" in v249_motion
    and "fun <T> MarbleMotionStyle.settleSpec(baseDurationMs: Int): FiniteAnimationSpec<T>"
    in v249_motion
    and "fun rememberReducedMotion()" in v249_motion
    and "ProvideMarbleMotion(" in files["marbleApp"]
    and "systemReducedMotion = rememberReducedMotion()" in files["marbleApp"]
    and "val appCalmMotion: Boolean = false" in files["models"]
    and 'item(key = "app-motion")' in files["settingsAppearance"]
    and "checked = s.appCalmMotion" in files["settingsAppearance"],
)

v249_home_studio = read("app/src/main/java/com/marbleng/app/model/HomeStudio.kt")
v249_home_test = read("app/src/test/java/com/marbleng/app/model/HomeStudioV249Test.kt")

check(
    "V249 Home has one designed order and the legacy switches are a floor under it",
    "enum class HomeSection" in v249_home_studio
    and "MARBLE_HOME_STUDIO_V249" in v249_home_studio
    and "fun order(raw: String): List<HomeSection>" in v249_home_studio
    and "fun visible(" in v249_home_studio
    and "fun isHidden(" in v249_home_studio
    and "fun move(orderRaw: String, section: HomeSection, steps: Int): String?" in v249_home_studio
    # A move past the end is refused, not wrapped: wrap-around is not a move the user asked for.
    and "fun canMove(" in v249_home_studio
    and "fun isBare(" in v249_home_studio
    and "val homeLayout: HomeLayout = HomeLayout()" in files["models"]
    and "val sectionOrder: String = HomeQuiet.calmOrder()" in files["models"]
    and "val hiddenSections: String = HomeQuiet.CALM_HIDDEN" in files["models"]
    # Both records are read on the way in and written on the way out, canonically, in one place.
    and "HomeLayout.of(" in files["store"]
    and "sectionOrder = HomeStudio.canonicalOrder(" in files["models"]
    and "hiddenSections = HomeStudio.canonicalHidden(" in files["models"]
    and "s.homeLayout.sectionOrder" in files["store"]
    and "legacyStatsVisible = settings.modularShowStats" in files["homeScreen"]
    and "homeSections.forEach { section ->" in files["homeScreen"]
    # MARBLE_FLOATING_DOCK_V258 — the studio left Settings. Home has one designed order, and no
    # page reorders, hides or deletes its blocks any more, so the two symbols that made the page a
    # Home editor must not come back into it. The model stays: it is still what reads the stored
    # records and what keeps the two legacy switches a floor.
    and "home-sections-studio" not in files["settingsAppearance"]
    and "HomeStudio.canMove(" not in files["settingsAppearance"]
    and "class HomeStudioV249Test" in v249_home_test
    and "fun `the two legacy switches are a floor, not a record the studio replaces`()"
    in v249_home_test
    and "fun `an empty Home is allowed and the model says so`()" in v249_home_test,
)

check(
    "V249 four themes and nine accents, on a page narrow enough to have to wrap them",
    # `amoled` was already understood by the resolver and unreachable from the UI: the fourth theme
    # needed a door, not a new preference.
    "\"dark\", \"amoled\", \"oled\", \"night\", \"trueblack\", \"true-black\", \"black\" -> true" in files["marbleTheme"]
    and "fun marbleTrueBlackSurfaces(scheme: ColorScheme): ColorScheme" in files["marbleColor"]
    and "fun isTrueBlack(themeId: String): Boolean" in files["marbleColor"]
    and "trueBlack = isTrueBlack(themeId)" in files["marbleTheme"]
    and "\"amoled\"," in files["settingsAppearance"]
    and 'trx("True Black")' in files["settingsAppearance"]
    # Nine 48dp swatches do not fit one 360dp row, so they wrap in fives — with a plain Row, not an
    # experimental FlowRow on a page people use every day.
    and "ACCENT_SWATCHES_PER_ROW: Int = 5" in files["settingsAppearance"]
    and "FlatAccent.entries.chunked(ACCENT_SWATCHES_PER_ROW)" in files["settingsAppearance"]
    and "SKY(\"sky\", \"Sky\")" in files["models"]
    and "PLUM(\"plum\", \"Plum\")" in files["models"]
    and "MOSS(\"moss\", \"Moss\")" in files["models"]
    # Expressive is the floor this sits on, not something the pass replaced.
    and "MotionScheme.expressive()" in files["marbleTheme"],
)

def v249_settings_arguments(source):
    """`(parameters, arguments)` for the bridge Kotlin generates around `AppSettings`.

    A data class gets a synthetic `copy$default` carrying one argument per parameter, one bitmask
    word per 32 of them, the receiver and a marker. The JVM refuses to *load* a class whose method
    takes more than 255 arguments — and it refuses at runtime, as a `ClassFormatError`, not at
    compile time. V249 added five loose notification settings to a class that was already at 241
    parameters and every test that touched settings failed at once (162 of them), with a compiler
    that had nothing to say. This is the invariant that should have existed before that.
    """
    start = source.index("data class AppSettings(")
    cursor = source.index("(", start)
    depth = 0
    while True:
        if source[cursor] == "(":
            depth += 1
        elif source[cursor] == ")":
            depth -= 1
            if depth == 0:
                break
        cursor += 1
    parameters = len(re.findall(r"^\s*(?:val|var)\s+\w+\s*:", source[start:cursor], re.M))
    return parameters, parameters + -(-parameters // 32) + 2


v249_parameters, v249_arguments = v249_settings_arguments(files["models"])

check(
    "V249 the settings class stays inside the JVM's 255-argument ceiling",
    # The floor keeps the counter honest: a rename would otherwise "pass" by matching nothing.
    v249_parameters >= 235
    and v249_arguments <= 255
    # Two grouped values, not seven loose fields, and the grouping is documented where it is used.
    and "data class ShadeRouteControl(" in files["models"]
    and "data class HomeLayout(" in files["models"]
    and "255" in files["models"]
    and "ClassFormatError" in files["models"],
)

v249_doc = read("docs/PERSIAN_JOIN_SHADE_STUDIO_AND_MAP_MOTION_V249.md")

check(
    "V249 the chapter, the README and the five tests record the pass",
    "## ۱. دو کلمهٔ اشتباه" in v249_doc
    and "## ۵. جدول اجرا" in v249_doc
    and "## ۶. آنچه عمداً انجام نشد" in v249_doc
    and "## ۷. تست" in v249_doc
    and "PERSIAN_JOIN_SHADE_STUDIO_AND_MAP_MOTION_V249.md" in files["readme"]
    and "is the newest chapter" in files["readme"]
    # Every new rule file has a host-JVM test that needs no device.
    and "class PersianOrthographyV249Test" in v249_orthography_test
    and "class UptimeTickerV249Test" in v249_ticker_test
    and "class MapMotionV249Test" in v249_map_test
    and "class HomeStudioV249Test" in v249_home_test
    and "class ShadeRouteStudioV249Test" in v249_shade_test,
)

check(
    "Design council aggregate sources keep management without a card rail",
    # MARBLE_SERVERS_DECLUTTER_V256 — "no duplicate card rail" is now literal: there is no rail at
    # all, and management is the header's sources entry plus the sheet behind it.
    'if (selectedId != "all") LazyRow(' not in files["serversScreen"]
    and 'contentDescription = trx("Manage sources")' in files["serversScreen"]
    and "librarySheetOpen = true" in files["serversScreen"]
    # MARBLE_ONE_SOURCE_SELECTOR_V285 — and only one control wears that label: the picker's own
    # manage button, never a header badge beside it.
    and files["serversScreen"].count('contentDescription = trx("Manage sources")') == 1
    # MARBLE_SERVERS_SELECTOR_V282 — the sweep control is the labelled Test-all pill; the polygon
    # that used to carry it alone (`servers-auto-select`) is gone, and its verb is the pill's hold.
    and 'testTag("servers-test-all")' in files["serversScreen"]
    and "servers-auto-select" not in files["serversScreen"],
)

# ---------------------------------------------------------------------------
# MARBLE_EXPRESSIVE_BENTO_V250
# ---------------------------------------------------------------------------
v250_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")
v250_settings_layout = read("app/src/main/java/com/marbleng/app/ui/SettingsHubLayout.kt")
v250_alignment_test = read("app/src/test/java/com/marbleng/app/ui/ServerActionAlignmentV250Test.kt")
v250_layout_test = read("app/src/test/java/com/marbleng/app/ui/SettingsHubLayoutV250Test.kt")
v250_doc = read("docs/EXPRESSIVE_BENTO_V250.md")

check(
    "V250 source and group cards reserve one trailing action column",
    "internal fun MarbleActionColumn(" in v250_surfaces
    and "MarbleSpec.HEADER_ACTION_SIZE_DP.dp" in v250_surfaces
    and 'server-group-action-' in files["serversScreen"]
    and 'server-source-action-' in files["serversScreen"]
    # MARBLE_SERVERS_SELECTOR_V282 — the rule is stronger, not weaker: a *group header* now carries
    # two targets (the test, then the overflow) in the same reserved 48dp column, and the card the
    # sheet draws keeps one column whatever its subscription is (test, then ⋯, or nothing at all for
    # "All sources"), so a long subscription name cannot move either.
    and 'MarbleActionColumn(tag = "server-group-action-' in files["serversScreen"]
    and 'tag = "server-source-action-" + card.id,' in files["serversScreen"]
    and "internal fun SourceLibraryCard(" in files["serversScreen"]
    and "class ServerActionAlignmentV250Test" in v250_alignment_test
    and "fun sourceCardsReserveTheActionColumnEvenWhenTheyHaveNoMenu()" in v250_alignment_test,
)

check(
    "V250 Settings is an adaptive bento that keeps every destination reachable",
    "internal object SettingsHubLayout" in v250_settings_layout
    and "fun rows(" in v250_settings_layout
    and "SettingsHubLayout.rows(" in files["settingsScreen"]
    and "MarbleExpressiveTile(" in files["settingsScreen"]
    and "SettingsCategoryChip(" in files["settingsScreen"]
    and "class SettingsHubLayoutV250Test" in v250_layout_test
    and "fun everyDestinationSurvivesTheBentoExactlyOnce()" in v250_layout_test,
)

check(
    "V250 Home keeps one connect control inside an expressive stage",
    # MARBLE_HOME_QUIET_V259 — the two stages became one. The shape, the petal mark and the state
    # colour live in `MarbleCalmStage` (MarbleHomeStudio) now, and Home hands it either the pill
    # (hero style) or the mode row (dock styles): still exactly one connect control per page.
    # MARBLE_HOME_HERO_V261 — the surface, its petal mark and its state-colour animation now live in
    # `MarbleHomeHero.kt` (`MarbleHeroPanel`), and `MarbleCalmStage` in the studio is the named adapter
    # onto it that Home and its test still call. The pin follows the code rather than the other way
    # round: the stage is drawn, it has one connect control, and the mark is in it.
    'label = "heroPanelStage"' in files["homeHeroUi"]
    and "MarbleHeroPanel(" in files["homeScreen"]
    and "MarbleConnectPill(" in files["homeScreen"]
    and "MarbleExpressiveTile(" in files["homeScreen"]
    and "MarblePetalMark(" in files["homeHeroUi"]
    and "internal fun MarbleHeroPanel(" in files["homeHeroUi"]
    and "val ticker = if (connected) faDigits(uptime) else \"\"" in files["homeScreen"],
)

v251_pages = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressivePages.kt")
v251_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")
v251_doc = read("docs/IP_IDENTITY_AND_EXPRESSIVE_MOTION_V251.md")

check(
    "V251 the expressive design is animated, and every Settings inner page uses the shared scaffold",
    "fun MarbleAmbientBackdrop(" in v251_pages
    and "fun MarbleOrbitLens(" in v251_surfaces
    and "val turn by transition.animateFloat(" in v251_surfaces
    and "motion.loops" in v251_surfaces
    and "MarbleAmbientBackdrop(" in files["marbleApp"]
    # One scaffold, and the old one is gone from the tree: a page cannot opt out of the design.
    and "fun MarbleExpressivePageScaffold(" in v251_pages
    and "fun MarbleSubPageScaffold(" not in files["marbleComponents"]
    and all(
        (ROOT / f"app/src/main/java/com/marbleng/app/ui/{name}").read_text(encoding="utf-8").count(
            "MarbleExpressivePageScaffold("
        ) >= expected
        for name, expected in (
            ("SettingsAppearancePages.kt", 4),
            ("SettingsConnectionPages.kt", 4),
            ("SettingsRoutingPages.kt", 4),
            # MARBLE_ABOUT_PAGE_V258 — About moved out of SettingsSystemPages into AboutScreen,
            # which draws a full-screen product page rather than a settings sub-page.
            ("SettingsSystemPages.kt", 4),
            ("SettingsTestingPages.kt", 3),
            ("SettingsJitterPages.kt", 1),
            ("SettingsNetworkCouncilPages.kt", 1),
            ("SettingsScreen.kt", 1),
            ("ServerFormsAndDetailPages.kt", 1),
        )
    ),
)

check(
    "V251 Servers has one sort control, and the vacancy became a measurement",
    "MarbleGlyph.FILTER" in files["serversScreen"]
    and "fun ServersFilterSheet(" in files["serversScreen"]
    # MARBLE_MAGIC_CONNECT_V286 — the hold and the new button are one flow, so the pin reads the
    # call both doors make; the ranking itself is unchanged.
    and "repo.magicConnect(onConnect)" in files["serversScreen"]
    and "MarbleMagicConnectButton(" in files["serversScreen"]
    # The duplicated dropdown is gone: the sheet owns ordering, and there is no second copy.
    and "sortMenuOpen" not in files["serversScreen"],
)

check(
    "V251 the chapter is written down and linked as the newest one",
    "## ۱. تب چهارم دیگر میان‌بر نیست" in v251_doc
    and "## ۵. جدول اجرا" in v251_doc
    and "## ۶. آنچه عمداً انجام نشد" in v251_doc
    and "## ۷. تست" in v251_doc
    and "IP_IDENTITY_AND_EXPRESSIVE_MOTION_V251.md" in files["readme"]
    and "IP_IDENTITY_AND_EXPRESSIVE_MOTION_V251.md` is the chapter before it" in files["readme"],
)

check(
    "V250 the new copy is Persian and the chapter records the reference without copying it",
    '"Your network, your way" to "' in files["persianLexicon"]
    and '"Choose server" to "' in files["persianLexicon"]
    and '"Find the fastest route" to "' in files["persianLexicon"]
    and "## ۱. مسئلهٔ سه‌نقطه‌ها" in v250_doc
    and "## ۵. تست" in v250_doc
    and "## ۶. آنچه عمداً انجام نشد" in v250_doc
    and "EXPRESSIVE_BENTO_V250.md" in files["readme"]
    and "کد Lumen وارد مخزن نشد" in v250_doc,
)

# ---------------------------------------------------------------------------
# MARBLE_EXPRESSIVE_STUDIO_V252 — seven-hub Settings Bento & M3 Expressive Home
# ---------------------------------------------------------------------------
v252_doc = read("docs/EXPRESSIVE_HOME_AND_SETTINGS_V252.md")
v252_test = read("app/src/test/java/com/marbleng/app/ui/ExpressiveStudioV252Test.kt")
v252_formatters = read("app/src/main/java/com/marbleng/app/ui/UiFormatters.kt")
v252_hub = read("app/src/main/java/com/marbleng/app/ui/SettingsHubLayout.kt")
v252_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")
v252_pages = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressivePages.kt")

check(
    "V252 Settings consolidates twenty-three destinations into seven broader hubs with inline topic switching",
    "enum class SettingsUmbrellaGroup(" in v252_hub
    and "APPEARANCE_UI(" in v252_hub
    and "CONNECTION_CORE(" in v252_hub
    and "ROUTING_BYPASS(" in v252_hub
    and "PING_SMART(" in v252_hub
    and "DNS_PRIVACY(" in v252_hub
    and "SUBSCRIPTIONS_BACKUP(" in v252_hub
    and "SYSTEM_DIAGNOSTICS(" in v252_hub
    and "fun umbrellaFor(destination: SettingsDestination): SettingsUmbrellaGroup" in v252_hub
    and "LocalSettingsUmbrellaNav" in v252_pages
    and "private fun SettingsUmbrellaTopicBar(" in v252_pages
    and "SettingsHubLayout.umbrellasForCategory(category)" in files["settingsScreen"],
)

check(
    "V252 Home and shared shell replace non-Expressive circles and grid lines with MaterialShapes and Morph",
    "enum class MarbleExpressiveMotif" in v252_surfaces
    and "Morph(marbleExpressivePolygon(" in v252_surfaces
    and "fun marbleAsymmetricShape(" in v252_surfaces
    and "fun marbleSelectionMorphShape(" in v252_surfaces
    # MARBLE_ONE_LANGUAGE_V281 — the second icon button is retired: the kit's MarbleIconButton is
    # now the expressive one (a polygon at rest, a circle under the thumb), so the surfaces file
    # keeps the morph the button is built from and no longer declares a competing button.
    and "fun marbleMorphingShape(" in v252_surfaces
    and "MarbleExpressiveIconButton(" not in v252_surfaces
    and "fun MarbleIconButton(" in files["marbleComponents"]
    # MARBLE_EXPRESSIVE_WAVE_V273 — the morphing `LoadingIndicator` is retired from these two
    # surfaces: every loader in the product is the Material 3 Expressive wave now, inscribed in the
    # exact box the spinner used to fill.
    and "MarbleWaveRing(" in files["shellUi"]
    and "MarbleWaveRing(" in files["homeScreen"]
    # MARBLE_POLISH_V282 — the ping/exit tile pair under the route strip is retired, so the tile
    # that framed it is too; the *rule* it was pinned for (no non-Expressive circle or grid line on
    # Home) is unchanged and is what the lines around this one still assert.
    and "HomeMetricBentoTile(" not in files["homeScreen"]
    and ".clip(CircleShape)" not in files["homeScreen"]
    and ".clip(CircleShape)" not in files["shellUi"]
    and "border(1.dp, colors.outlineVariant" not in v252_formatters,
)

check(
    "V252 the chapter, tests and Persian lexicon record the pass cleanly",
    "MARBLE_EXPRESSIVE_STUDIO_V252" in v252_doc
    and "## ۱. تنظیمات: هفت سرفصل کلی" in v252_doc
    and "## ۴. جدول اجرا" in v252_doc
    and "## ۵. آنچه عمداً انجام نشد" in v252_doc
    and "## ۶. تست" in v252_doc
    # MARBLE_IP_PASSPORT_V253 — the README's "newest chapter" crown moves with each pass; what
    # must never move is the link to this one.
    and "EXPRESSIVE_HOME_AND_SETTINGS_V252.md" in files["readme"]
    and "IP_PASSPORT_SETTINGS_POSITION_V253.md" in files["readme"]
    and "class ExpressiveStudioV252Test" in v252_test
    and "fun sevenBroaderUmbrellasPartitionAllTwentyThreeDestinationsExactlyOnce()" in v252_test
    and "fun expressiveScaffoldTopicBarSwitchesSiblingDestinationsInline()" in v252_test
    and '"Appearance & interface" to "' in files["persianLexicon"]
    and '"Connection & core" to "' in files["persianLexicon"],
)


# ---------------------------------------------------------------------------
# MARBLE_LIQUID_LENS_V262 — the dock was split into a container, a lens and an
# item view over one model. Every earlier pass that asserted a rule against
# `MarbleLumenDock.kt` now names the file that owns the rule, because the rule is
# unchanged: the material, the measurement, the spring and the caption did not
# change their minds, they changed their address.
# ---------------------------------------------------------------------------
v262_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v262_bar = read("app/src/main/java/com/marbleng/app/ui/LiquidLensNavigationBar.kt")
v262_lens_ui = read("app/src/main/java/com/marbleng/app/ui/GlassLensIndicator.kt")
v262_item = read("app/src/main/java/com/marbleng/app/ui/NavigationItemView.kt")
v262_lens_model = read("app/src/main/java/com/marbleng/app/model/LiquidLens.kt")
v262_doc = read("docs/LIQUID_LENS_NAV_V262.md")
v262_lens_test = read("app/src/test/java/com/marbleng/app/model/LiquidLensV262Test.kt")
v262_ui_test = read("app/src/test/java/com/marbleng/app/ui/LiquidLensDockV262UiTest.kt")

# ---------------------------------------------------------------------------
# MARBLE_LUMEN_DOCK_V256 — the dock is inset before it is measured, sized by a
# three-rung ladder, and its caption is transient.
# ---------------------------------------------------------------------------
v256_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v256_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v256_studio = read("app/src/main/java/com/marbleng/app/model/DockStudio.kt")
v256_intake = read("app/src/main/java/com/marbleng/app/model/ServerIntakeStudio.kt")
v256_grid = read("app/src/main/java/com/marbleng/app/ui/AddServerGrid.kt")
v256_bubble = read("app/src/main/java/com/marbleng/app/ui/ServerActionBubble.kt")
v256_ip = read("app/src/main/java/com/marbleng/app/ui/IpIdentityScreen.kt")
v256_home = files["homeScreen"]
v256_doc = read("docs/LUMEN_DOCK_AND_INTAKE_GRID_V256.md")
v256_model_test = read("app/src/test/java/com/marbleng/app/model/DockStudioV256Test.kt")
v256_ui_test = read("app/src/test/java/com/marbleng/app/ui/LumenDockV256Test.kt")

check(
    "V256 the dock pays for the system bar before it is measured",
    # The reported bug: the capsule's lower third under the system bar. The fix is an inset applied
    # to the container, and two passes instead of two overlapping ones — `safeDrawingPadding()` and
    # `navigationBars` together pay for the bottom twice and lift the pill a bar too high.
    "windowInsetsPadding(WindowInsets.navigationBars)" in v256_dock
    and "WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)"
    in v256_dock
    # The call site, not the word: the file's own comment names `safeDrawingPadding()` in order to
    # explain why it is *not* used next to `navigationBars`.
    and ".safeDrawingPadding()" not in v256_dock
    and "DockStudio.BOTTOM_MARGIN_DP" in v256_dock
    # MARBLE_FLOATING_DOCK_V258 — the 16dp constant became the default of an adjustable gap, so
    # the invariant now pins the setting: a floor, a ceiling, and the clamp that owns both.
    and "const val BOTTOM_MARGIN_DP: Int = DEFAULT_BOTTOM_GAP_DP" in v256_studio
    and "const val DEFAULT_BOTTOM_GAP_DP: Int = 22" in v256_studio
    and "const val MIN_BOTTOM_GAP_DP: Int = 8" in v256_studio
    and "const val MAX_BOTTOM_GAP_DP: Int = 44" in v256_studio
    and "fun bottomGapDp(gapDp: Int): Int = gapDp.coerceIn(MIN_BOTTOM_GAP_DP, MAX_BOTTOM_GAP_DP)"
    in v256_studio,
)

check(
    "V258 the ladder is 56/68/82 and every rung fits the clearance the screens reserve",
    # MARBLE_QUIET_TABS_V263 — the two-second hold and the rung that kept a caption are gone;
    # what remains is the height/padding/glyph ladder and the clearance arithmetic built on it.
    "MARBLE_QUIET_TABS_V263" in v256_studio
    and "EXPANDED_HOLD_MS" not in v256_studio
    and "showsCaptionsAlways" not in v256_studio
    # MARBLE_FLOATING_DOCK_V258 — eight dp between rungs was inside the noise of a screenshot, so
    # the ladder was rebuilt with a glyph and a padding that grow with it.
    and "DockSize.SMALL -> 56" in v256_studio
    and "DockSize.MEDIUM -> 68" in v256_studio
    and "DockSize.LARGE -> 82" in v256_studio
    and "DockSize.SMALL -> 20" in v256_studio
    and "DockSize.MEDIUM -> 24" in v256_studio
    and "DockSize.LARGE -> 28" in v256_studio
    and 'DockSize.MEDIUM -> "Bigger glyphs, a roomier capsule"' in v256_studio
    and 'DockSize.LARGE -> "Largest glyphs, the widest capsule"' in v256_studio
    and "fun clearanceDp(size: DockSize, gapDp: Int = DEFAULT_BOTTOM_GAP_DP): Int" in v256_studio
    and "fun fitsClearance(" in v256_studio
    and "fun ladderFits(" in v256_studio
    and "DampingRatioMediumBouncy" in v256_studio
    and "StiffnessMediumLow" in v256_studio
    # MARBLE_QUIET_TABS_V263 — no timer, no transient state and no spring-animated slot weight:
    # every slot is a fixed weight(1f), so a tap changes the page and nothing else.
    and "LaunchedEffect(selection)" not in v256_dock
    and "labelOpen" not in v256_dock
    and "EXPANDED_HOLD_MS" not in v256_dock
    and "Modifier.weight(1f)" in v256_dock
    and "AnimatedContent(" not in v262_item
    and "contentDescription = tab.label" in v262_item
    and "HapticFeedbackType.TextHandleMove" in v256_dock
    # MARBLE_LIQUID_LENS_V262 — the travel's spring lives in the model, so the rules are asserted
    # where they moved: the dock still reads the brief's pair instead of a tween, and
    # `LiquidLensV262Test` pins 0.75 / 400 against the framework's own constants below.
    and "LiquidLens.SPRING_DAMPING_RATIO" in v256_dock
    and "LiquidLens.SPRING_STIFFNESS" in v256_dock
    and "Spring.StiffnessMediumLow" in v256_dock
    and "Spring.DampingRatioMediumBouncy" in v262_lens_test
    and "Spring.StiffnessMediumLow" in v262_lens_test
    and "class DockStudioV256Test" in v256_model_test
    and "fun everyRungFitsTheClearanceTheScreensActuallyReserve()" in v256_model_test
    and "fun theClearanceEveryPageReservesGrowsWithTheChosenGap()" in v256_model_test
    and "fun aTapNeverOpensATabCaptionAtAnyRung()" in v256_ui_test,
)

check(
    "V256 three connection styles, one at a time, and the island is silent about batches",
    "enum class ConnectionWidgetStyle" in v256_studio
    and "val showsHomeHero: Boolean get() = this == HERO_CARD" in v256_studio
    and "val showsDockPower: Boolean get() = this == DOCK_ISLAND" in v256_studio
    and "val showsCenterTrigger: Boolean get() = this == CENTER_MORPH" in v256_studio
    and "internal fun MarbleConnectionIslandCapsule(" in v256_wings
    and "internal fun MarbleDockPowerButton(" in v256_wings
    and "internal fun MarbleCenterSpringTrigger(" in v256_wings
    and "dock-island-progress" in v256_wings
    and "FilledIconButton(" in v256_wings
    and "animateDpAsState(" in v256_wings
    and "repo.message.isNotBlank() && !repo.inlineProgressActive" in files["marbleApp"]
    and "MarbleLumenDock(" in files["marbleApp"]
    and "MarbleConnectionIslandCapsule(" in files["marbleApp"]
    and "MarbleDockPowerButton(" in files["marbleApp"]
    and "MarbleCenterSpringTrigger(" in files["marbleApp"],
)

check(
    "V258 Home honours its widgets, and no Settings page switches them off",
    "enum class HomeWidget" in v256_studio
    and "object HomeWidgets" in v256_studio
    and "val showRouteCard: Boolean = true" in files["models"]
    and "val showSpeedGraph: Boolean = true" in files["models"]
    and "val connectionStyle: String = ConnectionWidgetStyle.DEFAULT.id" in files["models"]
    and 'prefs.getBoolean("homeShowRouteCard", true)' in files["store"]
    and 'putString("homeConnectionStyle"' in files["store"]
    # MARBLE_FLOATING_DOCK_V258 — the four switches were removed from Settings: Home draws the
    # blocks it was designed with, and the stored record stays only so an old install keeps
    # reading its own defaults.
    and "HomeWidget.entries.forEachIndexed" not in files["settingsAppearance"]
    and "Home Settings" not in files["settingsAppearance"]
    # MARBLE_POLISH_V282 — the identity tile left Home, so the section is one gate, not a pair, and
    # the two parameters that existed only to draw it are gone instead of being left unread.
    and "visible = widgets.showRouteCard," in v256_home
    and "showIpBox" not in v256_home
    and "visible = widgets.showPresets" in v256_home
    and "visible = widgets.showSpeedGraph" in v256_home
    and "widgetStyle.showsHomeHero" in v256_home
    # MARBLE_HOME_HERO_V261 — one hero for every style. `HomeDockedStage` and `HomeHero` were the same
    # panel differing in one boolean; the boolean is now `connectInPanel`, passed to one composable, so
    # the pin is that the single stage is reached and that the boolean is the style.
    and "private fun HomeHeroStage(" in v256_home
    and "connectInPanel = widgetStyle.showsHomeHero" in v256_home
    # MARBLE_HOME_QUIET_V259 — both stages are the one Expressive surface now, so the hero is no
    # longer a squircle of its own (`shapes.extraLarge`): it is the asymmetric stage.
    and "marbleAsymmetricShape(prominent = true)" in files["homeHeroUi"]
    and "MarbleHeroPanel(" in v256_home,
)

check(
    "V256 Add Server is a 2x2 that reads the clipboard before it offers it",
    "enum class AddServerAction" in v256_intake
    and "object IntakeClassifier" in v256_intake
    and "fun subscriptionUrl(text: String?): String?" in v256_intake
    and "Subscription detected in clipboard: Tap to import" in v256_intake
    and "internal fun MarbleAddServerGrid(" in v256_grid
    # MARBLE_ONE_LANGUAGE_V281 — the cells are the kit's card now, at the control corner: one
    # card component in the product, and a cell you tap is a control.
    and "MarbleCard(" in v256_grid
    and "shape = RoundedCornerShape(MarbleRadius.CONTROL.dp)" in v256_grid
    and "MarbleAddServerGrid(" in files["serverForms"]
    and "MarbleClipboardNotePill(" in files["serverForms"]
    and "MarbleSegmentedControl(" not in files["serverForms"]
    and "private enum class AddSheetTab" not in files["serverForms"]
    and "fun theGridDispatchesTheVerbThatWasTapped()" in v256_ui_test,
)

check(
    "V256 the server overflow is a six-verb bubble anchored to its own button",
    "enum class ServerMenuAction" in v256_intake
    and "DELETE(\"delete\", \"Delete\", destructive = true)" in v256_intake
    and "internal fun ServerActionBubble(" in v256_bubble
    # MARBLE_ONE_LANGUAGE_V281 — same corner, named from the shape ladder instead of typed.
    and "RoundedCornerShape(MarbleRadius.TILE.dp)" in v256_bubble
    and "surfaceContainerHigh" in v256_bubble
    and "ServerActionBubble(" in files["serversScreen"]
    and "ServerQuickActionsSheet" not in files["serversScreen"]
    and "fun sixVerbsAndExactlyOneOfThemIsDestructive()" in v256_model_test,
)

check(
    "V256 the IP page prints a 32sp monospaced address and copies with a checkmark",
    "fontFamily = FontFamily.Monospace" in v256_ip
    # MARBLE_READABLE_SURFACES_V263 — 32sp stays the headline for a short address; a long IPv6
    # steps down and wraps, and the exit literal is never ellipsized again.
    and "if (longAddress) 20.sp else 32.sp" in v256_ip
    and "val longAddress = shown.length > 18" in v256_ip
    and "private fun IpIdentityFactsBadge(" in v256_ip
    and "private fun IpFactTile(" in v256_ip
    and "IpTileCopy.COPIED_HOLD_MS" in v256_ip
    and "MarbleGlyph.CHECK" in v256_ip
    and "const val COPIED_HOLD_MS: Long = 1_500L" in v256_intake
    and "titleMedium.copy(fontWeight = FontWeight.SemiBold)" in v256_ip,
)

check(
    "V256 the chapter, the README and the Persian lexicon record the pass",
    "MARBLE_LUMEN_DOCK_V256" in v256_doc
    and "## ۱. نوار پایین: چرا بریده می‌شد" in v256_doc
    and "## ۷. جدول اجرا" in v256_doc
    and "## ۸. آنچه عمداً انجام نشد" in v256_doc
    and "## ۹. تست‌ها" in v256_doc
    and "LUMEN_DOCK_AND_INTAKE_GRID_V256.md" in files["readme"]
    and "is the newest chapter" in files["readme"]
    and '"Dock island" to "' in files["persianLexicon"]
    and '"Clipboard" to "' in files["persianLexicon"]
    and '"Home Settings" to "' in files["persianLexicon"],
)


# ---------------------------------------------------------------------------
# MARBLE_ROUTING_ASSET_PIN_V257 — the release build's routing assets come from
# one commit, and the incident that proved why is written down.
# ---------------------------------------------------------------------------
v257_fetch = read("scripts/bundle-routing-assets.sh")
v257_fixture = read("scripts/test-routing-asset-pin.sh")
v257_build = files["buildWorkflow"]
v257_verify = workflow("verify.yml")
v257_doc = read("docs/ROUTING_ASSET_PIN_V257.md")

check(
    "V257 the routing assets are fetched from one commit, not from the branch",
    # The 2026-11-01 failure: `geoip.dat` and `geoip.dat.sha256sum` fetched separately by branch
    # path from a source that force-pushes a whole new snapshot on every publish. Two requests, two
    # snapshots, one failed comparison, no message. Branch paths may not be fetched at all now.
    "MARBLE_ROUTING_ASSET_PIN_V257" in v257_fetch
    and "repos/$REPO/branches/$REF" in v257_fetch
    and '"$RAW_BASE/$REPO/$sha/$name"' in v257_fetch
    and '"$RAW_BASE/$REPO/$sha/$name.sha256sum"' in v257_fetch
    and "$RAW_BASE/$REPO/$REF/" not in v257_fetch
    and "$CDN_BASE/$REPO@$REF/" not in v257_fetch
    and "MARBLE_ROUTING_ATTEMPTS" in v257_fetch
    # Retry the snapshot, never the torn request: the digest and the binary have to come from the
    # same commit, so a second attempt resolves a fresh one.
    and "resolve_sha" in v257_fetch
    and "did not verify" in v257_fetch
    # Say which digest disagreed, then install nothing at all.
    and "expected $expected, got $actual" in v257_fetch
    and "no verified routing snapshot" in v257_fetch
    and 'install -m 0644' in v257_fetch
    and "GITHUB_STEP_SUMMARY" in v257_fetch,
)

check(
    "V257 the build step calls that script and the fixtures run on every pull request",
    "Bundle verified Iran routing assets" in v257_build
    and "bash scripts/bundle-routing-assets.sh" in v257_build
    and "GITHUB_TOKEN: ${{ github.token }}" in v257_build
    # The inline, branch-path fetch is gone from the workflow: one implementation, one place to fix.
    and "Iran-v2ray-rules/release/geoip.dat" not in v257_build
    and "expected_geoip" not in v257_build
    and "./scripts/test-routing-asset-pin.sh" in v257_verify
    and "Routing asset pin fixtures" in v257_verify
    # The three fixtures: a clean install, the production race, and a run that must install nothing.
    and "clean snapshot installs the published pair" in v257_fixture
    and "did not verify" in v257_fixture
    and "installs nothing and says why" in v257_fixture
    and "queue.json" in v257_fixture,
)

check(
    "V257 the incident, its cause and its fix are recorded in the chapter chain",
    "MARBLE_ROUTING_ASSET_PIN_V257" in v257_doc
    and "## ۲. چه چیزی آن را کشت" in v257_doc
    and "## ۴. جدول اجرا" in v257_doc
    and "## ۶. آنچه عمداً انجام نشد" in v257_doc
    and "## ۷. تست" in v257_doc
    and "2026-11-01" in v257_doc
    and "force-push" in v257_doc
    and "ROUTING_ASSET_PIN_V257.md" in files["readme"]
    and "is the newest chapter" in files["readme"]
    and "LUMEN_DOCK_AND_INTAKE_GRID_V256.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_FLOATING_DOCK_V258 — the chapter, and the promise that the retired
# presentation cannot come back through a document.
# ---------------------------------------------------------------------------
v258_doc = read("docs/FLOATING_DOCK_AND_ABOUT_V258.md")

check(
    "V258 the chapter is written down and linked as the newest one",
    "MARBLE_FLOATING_DOCK_V258" in v258_doc
    and "MARBLE_PALETTE_STUDIO_V258" in v258_doc
    and "## ۱. حالت «چسبیده» حذف شد، نه پنهان" in v258_doc
    and "## ۳. نردبان: سه اندازه که واقعاً سه اندازه‌اند" in v258_doc
    and "## ۱۰. چهار پالت، نه یک رنگ" in v258_doc
    and "## ۱۲. تست" in v258_doc
    and "FLOATING_DOCK_AND_ABOUT_V258.md" in files["readme"]
    # MARBLE_CENTER_MORPH_STUDIO_V259 — the chapter chain moved on, so V258's link is asserted on
    # its own text rather than by borrowing the newest-chapter phrase V259 now owns.
    and "FLOATING_DOCK_AND_ABOUT_V258.md` is the chapter before it" in files["readme"]
    and "ROUTING_ASSET_PIN_V257.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_CENTER_MORPH_STUDIO_V259 / MARBLE_SETTINGS_TOP_AIR_V259 /
# MARBLE_HOME_QUIET_V259 — the centre trigger as an Expressive object, the
# Settings title box back at the top, and a Home that ships quiet.
# ---------------------------------------------------------------------------
v259_doc = read("docs/CENTER_MORPH_AND_QUIET_HOME_V259.md")
v259_studio = read("app/src/main/java/com/marbleng/app/model/DockStudio.kt")
v259_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v259_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v259_pages = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressivePages.kt")
v259_home = files["homeScreen"]
v259_home_ui = files["homeStudioUi"]
v259_home_hero = files["homeHeroUi"]
v259_quiet = files["homeQuiet"]
v259_store = files["store"]
v259_appearance = files["settingsAppearance"]
v259_model_test = read("app/src/test/java/com/marbleng/app/model/DockStudioCenterMorphV259Test.kt")
v259_ui_test = read("app/src/test/java/com/marbleng/app/ui/HomeQuietAndCentreMorphV259Test.kt")

check(
    "V259 the centre style is a bigger capsule and a bigger trigger, and the clearance follows it",
    # One constant, three consequences: the capsule grows, the circle outgrows a tab's, and the
    # scroll clearance every page reserves is derived from the taller capsule.
    "const val CENTER_PROUD_DP: Int = 8" in v259_studio
    and "fun centerDockHeightDp(size: DockSize): Int = heightDp(size) + CENTER_PROUD_DP"
    in v259_studio
    and "fun centerTriggerSizeDp(size: DockSize): Int" in v259_studio
    # MARBLE_STEADY_CONNECT_V264 — V259's animated bloom was the reported tab-shift bug. The
    # invariant now pins its replacement: one fixed width owned by the studio, not a second width
    # that opens on a tap.
    and "fun centerTriggerWidthDp(size: DockSize): Int" in v259_studio
    and "fun centerClearanceDp(size: DockSize, gapDp: Int = DEFAULT_BOTTOM_GAP_DP): Int" in v259_studio
    # The ladder V258 locked is untouched: the centre style is a step *above* it, not a new ladder.
    and "DockSize.SMALL -> 56" in v259_studio
    and "DockSize.MEDIUM -> 68" in v259_studio
    and "DockSize.LARGE -> 82" in v259_studio
    and "DockStudio.centerDockHeightDp(size)" in v259_dock
    and "centerProud: Boolean = false" in v259_dock
    and "DockStudio.centerClearanceDp(" in files["marbleApp"]
    and "settings.homeLayout.widgetStyle.showsCenterTrigger" in files["marbleApp"]
    # The trigger's material: a specular rim, a live halo inside one fixed square, and no bloom.
    and "DockStudio.centerTriggerSizeDp(size).dp" in v259_wings
    and "DockStudio.centerTriggerWidthDp(size).dp" in v259_wings
    and "dock-center-halo" in v259_wings
    and "DockStudio.centerGlyphDp(size).dp" in v259_wings
    # MARBLE_CENTER_TRIGGER_V260 — the object was rebuilt as a groove with a knob in it, so the
    # *material* assertions moved with it: what V259 promised (a bigger trigger, its own rim, a
    # halo while live) is still here, and the three stacked shadows and the flat white rim are the
    # two things the second review retired.
    and "DockStudio.centerKnobSizeDp(size).dp" in v259_wings
    and "RoundedCornerShape(DockStudio.innerRadiusDp(size).dp)" in v259_wings
    and "Color.White.copy(alpha = 0.26f)" in v259_wings
    and "elevation = 22.dp" not in v259_wings
    and "class DockStudioCenterMorphV259Test" in v259_model_test
    and "fun theCentreDockIsTallerAndItsTriggerOutgrowsEveryTab()" in v259_model_test
    and "fun theCentreClearanceCoversTheTallerCapsuleAtEveryGapAndRung()" in v259_model_test
    and "theCentreStyleDrawsItsProudTriggerAndKeepsAllFourTabs" in v259_ui_test,
)

check(
    "V259 a Settings inner page's title box sits at the top of the app",
    # 112dp of reserved title area was spent on nothing: the page's own heading is drawn in the
    # hero, 24dp below. One 64dp row instead, with the same scroll behaviour. The row itself, not
    # the word: the file's own comment names `MediumTopAppBar` to explain why the 112dp reservation
    # was the gap, so the call site is what is pinned.
    "\n            TopAppBar(" in v259_pages
    and "TopAppBarDefaults.topAppBarColors(" in v259_pages
    and "exitUntilCollapsedScrollBehavior" in v259_pages
    and "MARBLE_SETTINGS_TOP_AIR_V259" in v259_pages,
)

check(
    "V259 a first run shows the two focused Home sections and keeps all sections switchable",
    # A fresh install starts with exactly the connect control and live network/session data;
    # the heading and optional sections are hidden. Saved layouts remain preference-backed.
    "val CALM_SECTIONS: List<HomeSection> = listOf(" in v259_quiet
    and "HomeSection.HEADER," not in v259_quiet
    and "HomeSection.CONNECT," in v259_quiet
    and "HomeSection.STATS" in v259_quiet
    and "fun calmOrder(): String = HomeStudio.serialize(CALM_SECTIONS)" in v259_quiet
    and "fun calmHidden(): String" in v259_quiet
    and "fun toggle(" in v259_quiet
    and "legacyStatsVisible = if (section == HomeSection.STATS) !wasVisible else legacyStatsVisible"
    in v259_quiet
    and 'prefs.getString("homeSectionOrder", HomeQuiet.calmOrder())' in v259_store
    and 'prefs.getString("homeHiddenSections", HomeQuiet.CALM_HIDDEN)' in v259_store
    # Home draws the warm-up while the library is empty. MARBLE_HOME_DECLUTTER_V260 — the quiet
    # card that V259 added here (the `3/6` counter and its two verbs) was reported and deleted; the
    # arithmetic it printed stays in the model, because Settings' studio still reads it.
    and "MarbleWarmupRow(" in v259_home
    and "fun homeShowsWarmup(" in v259_home_ui
    and "MarbleQuietCard(" not in v259_home
    and 'item(key = "home-quiet-card")' not in v259_home
    and "fun homeShowsQuietCard(" not in v259_home_ui
    # The studio is back, one named switch per section, over a live preview of the order.
    and 'item(key = "home-section-switches")' in v259_appearance
    and "HomeQuiet.toggle(" in v259_appearance
    and "Every section, including the optional heading, stays user-switchable." in v259_appearance
    and ".clickable(role = Role.Switch)" in v259_appearance
    and "MarbleHomeSectionPreview(" in v259_appearance
    and 'testTag("home-section-switch-${section.id}")' in v259_appearance
    # The one designed surface both stages share.
    and "internal fun MarbleHeroPanel(" in v259_home_hero
    and "private fun HomeHeroStage(" in v259_home
    and "fun aFirstRunIsTheCalmLayoutAndNotTheFullOne()" in v259_model_test
    and "fun theLegacyFloorCannotMakeASwitchLookBroken()" in v259_model_test
    # MARBLE_HOME_DECLUTTER_V260 retired the card's test with the card, and replaced it with the test
    # that asserts the deletion; the stage's test is unchanged.
    and "theQuietCardIsGoneAndThePageNoLongerExplainsItsOwnModesty" in v259_ui_test
    and "theCalmStagePrintsItsOneNumberAndItsRoute" in v259_ui_test,
)

check(
    "V259 the chapter is written down and linked as the newest one",
    "MARBLE_CENTER_MORPH_STUDIO_V259" in v259_doc
    and "MARBLE_SETTINGS_TOP_AIR_V259" in v259_doc
    and "MARBLE_HOME_QUIET_V259" in v259_doc
    and "## ۱. مرکز نوار: یک دکمهٔ بزرگ‌تر، از جنس متریال تازه" in v259_doc
    and "## ۲. تنظیمات: باکس عنوان دیگر از بالای اپ فاصله ندارد" in v259_doc
    and "## ۳. صفحهٔ اصلی: نصب تازه در خلوت‌ترین حالت شروع می‌شود" in v259_doc
    and "## ۵. جدول اجرا" in v259_doc
    and "## ۶. آنچه عمداً انجام نشد" in v259_doc
    and "## ۷. تست" in v259_doc
    # MARBLE_DESIGN_COUNCIL_V260 — the crown moves with each pass; what must never move is the link.
    and "CENTER_MORPH_AND_QUIET_HOME_V259.md" in files["readme"]
    and "CENTER_MORPH_AND_QUIET_HOME_V259.md` is the chapter before it" in files["readme"]
    and "FLOATING_DOCK_AND_ABOUT_V258.md" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_DOCK_RADII_V260 / MARBLE_CENTER_TRIGGER_V260 /
# MARBLE_SERVER_PLAN_CARDS_V260 / MARBLE_HOME_DECLUTTER_V260 / MARBLE_ABOUT_REVIEW_V260
# — the design council's pass: one corner rule for the dock and everything in it,
# a centre control that is a switch rather than a disc, a Servers card that
# answers "how much and until when", a Home without its own repeats, and About
# rebuilt around the one thing it is for.
# ---------------------------------------------------------------------------
v260_doc = read("docs/DESIGN_COUNCIL_V260.md")
v260_studio = read("app/src/main/java/com/marbleng/app/model/DockStudio.kt")
v260_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")

check(
    "V260 the bar and everything inside it read one corner rule",
    # "The bar should be round and its buttons should be round to the same degree as it." One ratio
    # and one inset. MARBLE_GLASS_DOCK_V261 moved the ratio to 0.5 — a stadium — because the reader
    # reversed V260's *other* half of that judgement on a second look; the rule itself (one ratio, one
    # 6dp pull, nothing nested inventing its own curve) is what this invariant is about and it holds.
    "const val CORNER_RATIO: Float = 0.5f" in v260_studio
    and "fun cornerRadiusDp(size: DockSize): Float =" in v260_studio
    and "heightDp(size) / 2f" not in v260_studio
    and "const val INNER_CORNER_INSET_DP: Int = 6" in v260_studio
    and "fun innerRadiusDp(size: DockSize): Float =" in v260_studio
    and "fun centerTriggerRadiusDp(size: DockSize): Float = innerRadiusDp(size)" in v260_studio
    # The dock and the wings read the rule; nothing draws a stadium of its own any more.
    # MARBLE_LIQUID_LENS_V262 — the pill's shape is still the ladder's corner, handed to the
    # container and rounded once there. A tab now paints *no* pill at all (the lens is the
    # selection), so the nested curve it used to read is the lens's own — half its diameter, i.e.
    # a circle at rest — and the wings still read `innerRadiusDp`, asserted two lines down.
    and "val pillShape = RoundedCornerShape(corner)" in v262_bar
    and "corner = (height / 2f).dp" in v262_dock
    and "fun lensCornerDp(diameterDp: Float): Float" in v262_lens_model
    and "fun thePillReadsTheLaddersCornerAndTheBriefsPercent()" in v262_lens_test
    and "RoundedCornerShape(DockStudio.innerRadiusDp(size).dp)" in v259_wings
    and ".clip(RoundedCornerShape(percent = 50))\n            .background(container)" not in v259_wings
    and "theBarAndEverythingInItReadOneCornerRule" in files["planUiTest"],
)

check(
    "V260 the centre control is a groove with a knob, not a disc standing on three shadows",
    "const val CENTER_GROOVE_INSET_DP: Int = 4" in v260_studio
    and "fun centerKnobSizeDp(size: DockSize): Int =" in v260_studio
    and "DockStudio.centerKnobSizeDp(size).dp" in v259_wings
    and "DockStudio.CENTER_GROOVE_INSET_DP.dp" in v259_wings
    # One contact shadow and one tinted ambient: the three-layer stack is retired.
    and "elevation = 22.dp" not in v259_wings
    and "elevation = 12.dp" in v259_wings
    # MARBLE_STEADY_CONNECT_V264 — the state word and the measurement are no longer *drawn* beside
    # the knob: a visible word that opened on a tap was the second half of the reported bug. They
    # are spoken through semantics, and the groove is still the whole press target.
    and 'stateDescription = "$spokenState · $reading"' in v259_wings
    and "contentDescription = description" in v259_wings
    and "RoundedCornerShape(DockStudio.innerRadiusDp(size).dp)" in v259_wings
    and "theCentreTriggerIsAGrooveWithAKnobAndTheWholeGroovePresses" in files["planUiTest"]
    and "aLiveCentreTriggerSaysConnectedAndKeepsItsHalo" in files["planUiTest"],
)

check(
    "V260 a subscription card answers how much is left and when it stops",
    # The arithmetic is a pure model with its own test, and the card draws it rather than repeating
    # the rules: a bar only when there is a ceiling, one tone for the bar and the chip, calendar days
    # for the expiry, and the day itself in the calendar the reader thinks in.
    "MARBLE_SERVER_PLAN_CARDS_V260" in files["planStatus"]
    and "fun of(" in files["planStatus"]
    and "fun daysBetween(" in files["planStatus"]
    and "fun toneOf(" in files["planStatus"]
    and "fun expiryDate(" in files["planStatus"]
    and "object JalaliCalendar" in files["planStatus"]
    and "internal fun MarblePlanPlate(" in files["planCards"]
    and "internal fun MarbleSourceStripe(" in files["planCards"]
    and "internal fun sourceCardGround(" in files["planCards"]
    and "MarblePlanPlate(status = plan, persian = Tr.now.language == MarbleLanguage.FA)"
    in files["serversScreen"]
    and "alternate = index % 2 == 1" in files["serversScreen"]
    and "internal fun SourceLibraryCard(" in files["serversScreen"]
    # MARBLE_SERVERS_SELECTOR_V282 — the plate, the stripe and the zebra are the card's again, because
    # V282 kept the card as the sheet's only picker instead of inventing a second one. The selector
    # *does* draw one further stripe — the chosen subscription's, in the manager's own header — so both
    # claims are pinned rather than one replacing the other.
    and "MarbleSourceStripe(id = subscription.id, selected = false, height = 46.dp)"
    in files["serversScreen"]
    and "MarbleSourceStripe(id = card.id, selected = selected)" in files["serversScreen"]
    # Tests: the model's calendar and tones, and the inflated card's plate.
    and "fun aPlanWithNoCeilingDrawsNoBarAndSaysSoInWords()" in files["planUiTest"]
    and "fun expiryIsCountedInCalendarDaysNotInHours()" in files["planTest"]
    and "fun theExpiryDayIsPrintedInTheCalendarTheReaderThinksIn()" in files["planTest"]
    and "fun aProviderThatReportsMoreTrafficThanTheCeilingNeverDrawsABarBackwards()"
    in files["planTest"],
)

check(
    "V260 Home lost its repeats and no longer explains its own modesty",
    # The quiet card, the fourth quick tile, the QR button in the header, the section label above the
    # route card and the two rows of duplicated throughput tiles are all gone — each one named here
    # so a later pass cannot quietly put them back.
    "MarbleQuietCard(" not in files["homeStudioUi"]
    and "homeShowsQuietCard" not in files["homeStudioUi"]
    and "quiet-card" not in files["homeScreen"]
    and 'title = trx("Add manually")' not in files["homeStudioUi"]
    and "MarbleGlyph.QR" not in files["homeScreen"]
    and "MarbleSectionHeader(title = trx(\"Active Route\"))" not in files["homeScreen"]
    and "HomeStatTile(" not in files["homeScreen"]
    and "private fun HomeReading(" in files["homeScreen"]
    and "theQuietCardIsGoneAndThePageNoLongerExplainsItsOwnModesty" in v259_ui_test
    and "theWarmupRowIsTwoKeysAndEachOneDispatches" in v259_ui_test,
)

check(
    "V260 About says what the build is, once",
    # One identity band, one monospaced build line, four cores, and each verb exactly once.
    "about-build-line" in files["about"]
    and "MarbleFactPill" not in files["about"]
    and "AboutFactPill" not in files["about"]
    and 'title = trx("Built on")' in files["about"]
    and 'badge = faDigits("4")' in files["about"]
    and 'id = "app",' not in files["about"]
    and "MarbleButton(" not in files["about"]
    and "marbleAsymmetricShape(prominent = true)" in files["about"]
    and "MarbleAboutOrbitButton(" in files["about"],
)

check(
    "V260 the chapter is written down and linked as the newest one",
    "MARBLE_DESIGN_COUNCIL_V260" in v260_doc
    and "## ۱. نوار تب: یک قاعدهٔ گردی برای خودش و هرچه درونش است" in v260_doc
    and "## ۲. دکمهٔ اتصال وسط: از دیسک تا کلید" in v260_doc
    and "## ۳. صفحهٔ اصلی: حذف تکرار، نه حذف امکانات" in v260_doc
    and "## ۴. صفحهٔ سرورها: هر ساب یک رنگ، و یک پلاک برنامه" in v260_doc
    and "## ۵. درباره: چیزی که این نسخه هست، یک‌بار" in v260_doc
    and "## ۶. شورای طراحی و جدول اجرا" in v260_doc
    and "## ۷. تست" in v260_doc
    # MARBLE_GLASS_DOCK_V261 — the README's "newest chapter" crown moves with each pass; what must
    # never move is the link to this one.
    and "DESIGN_COUNCIL_V260.md" in files["readme"]
    and "DESIGN_COUNCIL_V260.md` is the chapter before it" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_GLASS_DOCK_V261 — one glass capsule with a travelling lens, one honest hero, and one verb
# per action across the product.
# ---------------------------------------------------------------------------
v261_glass = read("app/src/main/java/com/marbleng/app/model/GlassDock.kt")
v261_hero = read("app/src/main/java/com/marbleng/app/model/HomeHero.kt")
v261_dock_ui = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v261_hero_ui = read("app/src/main/java/com/marbleng/app/ui/MarbleHomeHero.kt")
v261_doc = read("docs/GLASS_DOCK_AND_HERO_V261.md")
v261_glass_test = read("app/src/test/java/com/marbleng/app/model/GlassDockV261Test.kt")
v261_hero_test = read("app/src/test/java/com/marbleng/app/model/HomeHeroV261Test.kt")
v261_dock_test = read("app/src/test/java/com/marbleng/app/ui/GlassDockV261UiTest.kt")

check(
    "V261 the dock is a narrower, rounder glass capsule with one travelling lens",
    # The capsule is deliberately not full-bleed, and it does not stretch on a tablet.
    "const val HORIZONTAL_MARGIN_DP: Int = 30" in v260_studio
    and "const val MAX_WIDTH_DP: Int = 520" in v260_studio
    and "const val CORNER_RATIO: Float = 0.5f" in v260_studio
    # One aperture, placed from measurements rather than from an evenly divided row.
    and "const val MARKER: String = \"MARBLE_GLASS_DOCK_V261\"" in v261_glass
    and "fun apertureLeftPx(" in v261_glass
    and "fun lensRadiusDp(" in v261_glass
    # MARBLE_LIQUID_LENS_V262 — the aperture became a lens and the dock became three files. Every
    # decision this check is about survived the move: the clamp is still the one `GlassDock`
    # publishes, the placement is still *measured*, the material is still a rim and a wash, and a
    # selected tab still paints no pill of its own.
    and "GlassDock.apertureLeftPx(" in v262_lens_model
    and "LiquidLens.lensLeftPx(" in v262_bar
    and "GlassLensIndicator(" in v262_bar
    and 'lensTag: String = "lumen-glass-lens"' in v262_bar
    and "fun DrawScope.drawCapsuleMaterial(" in v262_bar
    and "GlassDock.SURFACE_ALPHA" in v262_bar
    and "LiquidLens.PILL_BORDER_ALPHA" in v262_bar
    and "LiquidLens.PILL_BORDER_FLOOR_ALPHA" in v262_bar
    and "colors.outlineVariant" not in v262_bar
    and "secondaryContainer" not in v262_bar
    and "secondaryContainer" not in v262_item
    # A selected tab paints no pill: the lens is the selection. The item view may paint nothing but
    # its counter and its connection light, which are decorations with their own anchors.
    and ".background(container)" not in v262_item
    and "detectHorizontalDragGestures" in v262_bar
    and "LiquidLensSlotReporter" in v262_bar
    and "override fun reportSlot(index: Int, bounds: Rect)" in v262_bar
    and "slotHost.reportSlot(index, bounds)" in v262_dock
    and "class GlassDockV261Test" in v261_glass_test
    and "class GlassDockV261UiTest" in v261_dock_test
    # The draw scope reads no theme and no translation, which is what makes the material testable.
    and "MaterialTheme" not in v261_glass,
)

check(
    "V261 Home's hero carries ping, jitter, uptime, the server and the exit address on one surface",
    "const val MARKER: String = \"MARBLE_HOME_HERO_V261\"" in v261_hero
    and "const val ABSENT: String" in v261_hero
    and "enum class HeroTone" in v261_hero
    and "data class HeroMetric(" in v261_hero
    and "data class HomeHeroSnapshot(" in v261_hero
    and "fun pingTone(pingMs: Int): HeroTone?" in v261_hero
    and "fun jitterTone(jitterMs: Int): HeroTone?" in v261_hero
    and "HeroMetricKind.JITTER" in v261_hero
    and "HeroMetricKind.UPTIME" in v261_hero
    and "HeroMetricKind.EXIT" in v261_hero
    # One panel, drawn by one composable, used by one call site for every connection style.
    and "internal fun MarbleHeroPanel(" in v261_hero_ui
    and "internal fun HeroMetricGrid(" in v261_hero_ui
    and 'testTag("home-hero-metrics")' in v261_hero_ui
    and 'testTag("home-hero-metric-${metric.kind.id}")' in v261_hero_ui
    and "HomeHeroStudio.metrics(" in files["homeScreen"]
    and "HomeHeroSnapshot(" in files["homeScreen"]
    # The two old stages are gone, not left beside the new one.
    and "private fun HomeDockedStage(" not in v256_home
    and "private fun HomeHero(" not in v256_home
    and "class HomeHeroV261Test" in v261_hero_test,
)

check(
    "V261 one verb per action, across the pages that had two",
    # Servers: one reset, one scope, and sorting is not a filter.
    "fun clearedFilters(" in read("app/src/main/java/com/marbleng/app/core/ServersQuery.kt")
    and "fun narrows(" in read("app/src/main/java/com/marbleng/app/core/ServersQuery.kt")
    and "private fun resetServersFilters(" in read("app/src/main/java/com/marbleng/app/ui/ServersScreen.kt")
    and read("app/src/main/java/com/marbleng/app/ui/ServersScreen.kt").count("resetServersFilters(") == 4
    # The IP page: one refresh (the header's, the only one that can also stop a sweep) and one copy.
    and read("app/src/main/java/com/marbleng/app/ui/IpIdentityScreen.kt").count("repo.refreshIpStack(force = true)") == 2
    and "onRefresh" not in read("app/src/main/java/com/marbleng/app/ui/IpIdentityScreen.kt")
    # Settings: the two apply buttons became one and a footer.
    and read("app/src/main/java/com/marbleng/app/ui/SettingsNetworkCouncilPages.kt").count(
        "repo.applyNetworkCouncilPlan()"
    ) == 1
    # Settings: the hub's top-right corner holds one object, not a decoration beside a door.
    and "MarblePetalMark(" not in files["settingsScreen"]
    and "MarbleAboutOrbitButton(" in files["settingsScreen"]
    # Settings: the heading no longer repeats the row under it.
    and 'MarbleSectionHeader(title = trx("Identity Guard"))' not in
        read("app/src/main/java/com/marbleng/app/ui/SettingsTestingPages.kt"),
)

check(
    "V261 the chapter is written down and linked in the chapter chain",
    "MARBLE_GLASS_DOCK_V261" in v261_doc
    and "## ۱. نوار تب: یک کپسول شیشه‌ای با یک لنزِ مسافر" in v261_doc
    and "## ۲. قهرمانِ صفحهٔ اصلی: چهار عدد، یک سطح" in v261_doc
    and "## ۳. کنترل‌های تکراری که حذف شدند" in v261_doc
    and "## ۴. جدول اجرا" in v261_doc
    and "## ۵. آنچه عمداً انجام نشد" in v261_doc
    and "## ۶. تست" in v261_doc
    and "GLASS_DOCK_AND_HERO_V261.md" in files["readme"]
    # MARBLE_LIQUID_LENS_V262 — the crown moved to the lens chapter; this one is now asserted by
    # its own link in the chain, which is the part of a chapter that must never move.
    and "GLASS_DOCK_AND_HERO_V261.md` is the chapter before it" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_LIQUID_LENS_V262 — the flat aperture became a convex lens, the dock
# became three files, and every number the material draws with became a model.
# ---------------------------------------------------------------------------
check(
    "V262 the pill is a lifted stadium with a soft hairline and a glass lens in it",
    # The brief's own numbers, in the model where the JVM test can pin them.
    'const val MARKER: String = "MARBLE_LIQUID_LENS_V262"' in v262_lens_model
    and "const val PILL_SHADOW_BLUR_DP: Int = 16" in v262_lens_model
    and "const val PILL_SHADOW_OFFSET_Y_DP: Float = 4f" in v262_lens_model
    and "const val PILL_SHADOW_ALPHA: Float = 0.08f" in v262_lens_model
    and "const val PILL_BORDER_DP: Float = 1f" in v262_lens_model
    and "const val PILL_BORDER_ALPHA: Float = 0.6f" in v262_lens_model
    and "const val PILL_CORNER_PERCENT: Int = 50" in v262_lens_model
    and "const val GLASS_ALPHA_LIGHT: Float = 0.55f" in v262_lens_model
    and "const val GLASS_BLUR_RADIUS_PX: Float = 12f" in v262_lens_model
    and "const val GLASS_RIM_DP: Float = 1.5f" in v262_lens_model
    and "const val GLASS_RIM_START_ALPHA: Float = 0.95f" in v262_lens_model
    and "const val GLASS_RIM_END_ALPHA: Float = 0.15f" in v262_lens_model
    and "const val MAGNIFICATION: Float = 1.28f" in v262_lens_model
    and "const val MAX_STRETCH: Float = 0.15f" in v262_lens_model
    and "const val MAX_SQUASH: Float = 0.08f" in v262_lens_model
    and "const val SPRING_DAMPING_RATIO: Float = 0.75f" in v262_lens_model
    and "const val SPRING_STIFFNESS: Float = 400f" in v262_lens_model
    # The container draws it: shadow, material, measured placement, drag.
    and ".shadow(" in v262_bar
    and "LiquidLens.PILL_SHADOW_BLUR_DP.dp" in v262_bar
    and "LiquidLens.PILL_SHADOW_OFFSET_Y_DP.dp" in v262_bar
    and "fun DrawScope.drawCapsuleMaterial(" in v262_bar
    and "LiquidLens.PILL_BORDER_DP.dp.toPx()" in v262_bar
    and "GlassLensIndicator(" in v262_bar
    and "onPlaced" in v262_bar
    and "boundsInRoot()" in v262_bar
    and "LiquidLens.lensLeftPx(" in v262_bar
    and "detectHorizontalDragGestures" in v262_bar
    # The lens is glass: a blurred sample of the bar, a caustic, a graded rim, a band, an arc.
    # The blur is Compose's own effect (the same `RenderEffect.createBlurEffect` the brief names,
    # built by the framework under `Modifier.blur`), and its radius is the model's pixel value
    # converted once — never a second number written into the composable.
    and "Modifier.blur(blurRadius)" in v262_lens_ui
    and "LiquidLens.GLASS_BLUR_RADIUS_PX.toDp()" in v262_lens_ui
    and "Build.VERSION_CODES.S" in v262_lens_ui
    and "LiquidLens.GLASS_ACCENT_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_CAUSTIC_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_RIM_START_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_RIM_END_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_BAND_TOP_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_ARC_START_DEG" in v262_lens_ui
    and "LiquidLens.GLASS_HOTSPOT_ALPHA" in v262_lens_ui
    and "LiquidLens.GLASS_FROST_ALPHA" in v262_lens_ui
    and "backdrop(this, heldPosition.value ?: travel.value)" in v262_lens_ui
    # …and its travel, its stretch and its opacity are read in the layer, never in composition.
    and "val travel = remember { Animatable(0f) }" in v262_lens_ui
    and "translationX = if (heldPosition.value == null) travel.value else 0f" in v262_lens_ui
    and ".absoluteOffset { IntOffset(heldPosition.value?.roundToInt() ?: 0, 0) }" in v262_lens_ui
    and "LiquidLens.deformation(if (heldPosition.value != null) 0f else travel.velocity)" in v262_lens_ui
    and "animateTo(targetLeftPx, settleSpec)" in v262_lens_ui
    and "snap()" in v262_lens_ui
    # The models own the numbers: a composable that restated the pane's 0.55 would drift from
    # the test that pins it.
    and "0.55f" not in v262_lens_ui
    and "LiquidLensV262Test" in v262_lens_test
    and "LiquidLensDockV262UiTest" in v262_ui_test,
)

check(
    "V262 a tab magnifies under the lens, and its badge and light keep their anchors",
    "LiquidLens.MAGNIFICATION" in v262_item
    and "LiquidLens.REST_SCALE" in v262_item
    and "LiquidLens.GLYPH_WEIGHT_ACTIVE" in v262_item
    and "graphicsLayer {" in v262_item
    and "glyphScale.value" in v262_item
    and "glyphWeight.value" in v262_item
    and "statusPresence.value" in v262_item
    and "LiquidLens.STATUS_DOT_SCALE" in v262_item
    and "LiquidLens.STATUS_DOT_LIFT_DP" in v262_item
    and "translationY = -statusLiftPx * presence" in v262_item
    # MARBLE_QUIET_TABS_V263 — the caption was a transition and a removal; now it is not composed
    # at all. The word lives on the slot's contentDescription, and the badge always prints its
    # number instead of collapsing into a mute dot while the caption is closed.
    and "AnimatedContent(" not in v262_item
    and "scaleIn(initialScale = 0.82f) + fadeIn()" not in v262_item
    and "Box(modifier = Modifier.size(0.dp))" not in v262_item
    and "contentDescription = tab.label" in v262_item
    and "MARBLE_QUIET_TABS_V263" in v262_item
    # The counter is anchored to the icon box, and it does not zoom with the glyph.
    and "DockBadge(" in v262_item
    and "Modifier.align(Alignment.TopEnd)" in v262_item
    and "lumen-tab-status-" in v262_item
    and "LiquidDockSpec.badgeLabel(" in v262_item
    and "faDigits(" in v262_item
    # The five slots, the tags and the callbacks the product already promised.
    and "MarbleLumenDock(" in files["marbleApp"]
    and "LiquidLensNavigationBar(" in v262_dock
    and "onPlaced = { bounds -> slotHost.reportSlot(index, bounds) }" in v262_dock
    and 'testTag = "lumen-tab-${tab.key}"' in v262_dock
    and 'badgeTag = "lumen-tab-count-${tab.key}"' in v262_dock
    and "center?.let { trigger ->" in v262_dock
    and "if (trailing != null) trailing()" in v262_dock
    and "EXPANDED_HOLD_MS" not in v262_dock
    and "Modifier.weight(1f)" in v262_dock
    and "HapticFeedbackType.TextHandleMove" in v262_dock
    and "lumen-glass-lens" in v262_bar,
)

check(
    "V262 the chapter is written down and linked as the newest one",
    "MARBLE_LIQUID_LENS_V262" in v262_doc
    and "## ۱. کپسول: یک شیء شیشه‌ای روی صفحه، با گوشهٔ نردبان" in v262_doc
    and "## ۲. لنز: شیشهٔ محدب، نه هایلایت" in v262_doc
    and "## ۳. فیزیک: فنر، کشیدگی و فرونشستن" in v262_doc
    and "## ۴. معماری: سه فایل، یک نوار" in v262_doc
    and "## ۶. جدول اجرا" in v262_doc
    and "## ۷. آنچه عمداً انجام نشد" in v262_doc
    and "## ۸. تست" in v262_doc
    and "LIQUID_LENS_NAV_V262.md" in files["readme"]
    and "LIQUID_LENS_NAV_V262.md` is the previous lens chapter" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_QUIET_TABS_V263 / MARBLE_READABLE_SURFACES_V263 — two reader reports:
# a tab's name must not unfold beside its glyph on a tap, and the small
# Material 3 Expressive polygons must not cut the ends off the facts on IP
# and About. The old chapters keep their own invariants (with the caption
# claims inverted above); these pin the new rules and the new chapter.
# ---------------------------------------------------------------------------
v263_studio = read("app/src/main/java/com/marbleng/app/model/DockStudio.kt")
v263_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v263_item = read("app/src/main/java/com/marbleng/app/ui/NavigationItemView.kt")
v263_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")
v263_ip = read("app/src/main/java/com/marbleng/app/ui/IpIdentityScreen.kt")
v263_about = read("app/src/main/java/com/marbleng/app/ui/AboutScreen.kt")
v263_settings = read("app/src/main/java/com/marbleng/app/ui/SettingsAppearancePages.kt")
v263_doc = read("docs/QUIET_TABS_AND_READABLE_SURFACES_V263.md")
v263_test = read("app/src/test/java/com/marbleng/app/ui/ReadableSurfacesV263Test.kt")
v263_float_test = read("app/src/test/java/com/marbleng/app/ui/FloatingDockV258Test.kt")

check(
    "V263 a tap changes the page and never opens a tab name beside its glyph",
    "MARBLE_QUIET_TABS_V263" in v263_studio
    and "MARBLE_QUIET_TABS_V263" in v263_dock
    and "MARBLE_QUIET_TABS_V263" in v263_item
    # The whole mechanism is retired, not merely hidden behind a flag.
    and "EXPANDED_HOLD_MS" not in v263_studio
    and "showsCaptionsAlways" not in v263_studio
    and "labelOpen" not in v263_dock
    and "LaunchedEffect(selection)" not in v263_dock
    and "animateFloatAsState(" not in v263_dock
    and "Modifier.weight(1f)" in v263_dock
    and "AnimatedContent(" not in v263_item
    and "Modifier.size(0.dp)" not in v263_item
    # The name is still spoken, and the notification count is still printed.
    and "contentDescription = tab.label" in v263_item
    and "faDigits(LiquidDockSpec.badgeLabel(count))" in v263_item
    # Settings no longer promises a word that opens.
    and "Classic opens the selected word for a moment" not in v263_settings
    and "Every size is icon-only; tapping a tab never opens its name beside the glyph."
    in v263_settings
    and 'DockSize.MEDIUM -> "Bigger glyphs, a roomier capsule"' in v263_studio,
)

check(
    "V263 an expressive polygon is a badge and a reading surface is a rounded rectangle",
    "internal val MarbleReadingShape: Shape" in v263_surfaces
    and "RoundedCornerShape(MarbleSpec.CARD_CORNER_DP.dp)" in v263_surfaces
    and "a polygon is a badge, never a reading container" in v263_surfaces
    and ".clip(MarbleReadingShape)" in v263_ip
    and ".clip(MarbleReadingShape)" in v263_about
    # The two container clips that cut characters off are gone; the badges survive.
    and ".clip(marbleExpressiveShape(motif))\n            .background(colors.surfaceContainerLow)"
    not in v263_ip
    and ".clip(marbleExpressiveShape(core.motif))\n            .background(colors.surfaceContainerLow)"
    not in v263_about
    and ".clip(marbleExpressiveShape(motif))" in v263_ip
    and ".clip(marbleExpressiveShape(core.motif))" in v263_about
    # Facts are printed in full: no ellipsis on the headline, the stack tile or the core tag.
    and "val longAddress = shown.length > 18" in v263_ip
    and "if (longAddress) 20.sp else 32.sp" in v263_ip
    and "maxLines = 3,\n            overflow = TextOverflow.Ellipsis" not in v263_ip
    and "about-build-line" in v263_about
    and "maxLines = 2,\n                    modifier = Modifier.testTag" not in v263_about,
)

check(
    "V263 the chapter, the README and the regression test record the pass",
    "MARBLE_QUIET_TABS_V263" in v263_doc
    and "MARBLE_READABLE_SURFACES_V263" in v263_doc
    and "## ۱. تب: یک ضربه یعنی یک صفحه، و بس" in v263_doc
    and "## ۲. سطح خوانا: چندضلعی نشان است، نه قاب متن" in v263_doc
    and "## ۴. تست و ناورداها" in v263_doc
    and "QUIET_TABS_AND_READABLE_SURFACES_V263.md" in files["readme"]
    and "class ReadableSurfacesV263Test" in v263_test
    and "fun aTabIsOneSteadyGlyphAndItsNameIsAnAccessibleLabel()" in v263_test
    and "fun aPolygonIsABadgeNeverAReadingContainer()" in v263_test
    and "fun aTapNeverOpensATabCaptionAtAnyRung()" in v256_ui_test
    and "fun noRungKeepsACaption()" in v263_float_test,
)

check(
    "V263 the pinned-core smoke survives a flaky Go module proxy",
    # MARBLE_VERIFY_PROXY_RESILIENCE_V263 — three consecutive PR runs died at the same step with
    # `stream error: INTERNAL_ERROR; received from peer` from proxy.golang.org while fetching a
    # module zip. That is a network failure, not a broken core. The step forces HTTP/1.1 for the
    # downloads and retries each Go command a bounded three times; a real compile, link or test
    # failure still fails the step on the last attempt.
    "GODEBUG: http2client=0" in files["verify"]
    and "for attempt in 1 2 3" in files["verify"]
    and "marble_go env GOTOOLCHAIN=auto CGO_ENABLED=0 go test" in files["verify"]
    and "marble_go env \\" in files["verify"]
    and 'echo "::error::Go command still failing after three attempts: $*"' in files["verify"],
)

# ---------------------------------------------------------------------------
# MARBLE_STEADY_CONNECT_V264 / MARBLE_PRISM_MARK_V264 — two reader reports: the
# centre connect button moved the tabs when the tunnel changed state, and a word
# opened beside it that must not; plus an app icon that had no silhouette, no
# weight and no themed-icon answer. One state table for the three controls, one
# fixed footprint for the dock, and one faceted mark for all launcher shapes.
# ---------------------------------------------------------------------------
v264_model = read("app/src/main/java/com/marbleng/app/model/ConnectControl.kt")
v264_studio = read("app/src/main/java/com/marbleng/app/model/DockStudio.kt")
v264_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v264_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleLumenDock.kt")
v264_shell = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveShell.kt")
v264_model_test = read("app/src/test/java/com/marbleng/app/model/ConnectControlV264Test.kt")
v264_ui_test = read("app/src/test/java/com/marbleng/app/ui/SteadyConnectControlsV264Test.kt")
v264_fg = read("app/src/main/res/drawable/ic_launcher_foreground.xml")
v264_mono = read("app/src/main/res/drawable/ic_launcher_monochrome.xml")
v264_bg = read("app/src/main/res/drawable/ic_launcher_background.xml")
v264_fallback = read("app/src/main/res/mipmap-anydpi/ic_launcher.xml")
v264_adaptive = read("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
v264_prism = read("app/src/main/res/drawable/ic_marble_prism.xml")
v264_notification = read("app/src/main/res/drawable/ic_notification.xml")
v264_tile = read("app/src/main/res/drawable/ic_quick_tile.xml")
v264_doc = read("docs/STEADY_CONNECT_AND_PRISM_MARK_V264.md")

v264_path = re.compile(r'android:pathData="([^"]+)"')
v264_fg_paths = v264_path.findall(v264_fg)
v264_mono_paths = v264_path.findall(v264_mono)
v264_fallback_paths = v264_path.findall(v264_fallback)

check(
    "V264 one pure state table backs all three connect controls",
    "object ConnectControl" in v264_model
    and "fun phaseOf(raw: String?)" in v264_model
    and "ConnectPhase.BLOCKED" in v264_model
    and "ConnectAction.NONE" in v264_model
    and "fun pressable(phase: ConnectPhase): Boolean" in v264_model
    and "val phase: ConnectPhase" in v264_wings
    and "ConnectControl.phaseOf(connected, connecting, disconnecting, blocked)" in v264_shell
    # The verb is read at press time in both adapters, never captured by a stale lambda.
    and "ConnectControl.actionOf(ConnectControl.phaseOf(repo.state))" in files["marbleApp"]
    and "ConnectControl.actionOf(ConnectControl.phaseOf(repo.state))" in files["homeScreen"]
    and "blocked = blocked" in files["homeScreen"]
    and 'ConnectPhase.BLOCKED -> trx("Reset")' in files["homeScreen"]
    and "class ConnectControlV264Test" in v264_model_test,
)

check(
    "V264 the centre trigger and the island own one fixed width in every phase",
    "fun centerTriggerWidthDp(size: DockSize): Int" in v264_studio
    and "fun islandWidthDp(size: DockSize): Int" in v264_studio
    and "fun batchCompactLabel(done: Int, total: Int): String" in v264_studio
    and ".width(centerSlotWidth)" in v264_dock
    and "DockStudio.centerTriggerWidthDp(size)" in v264_dock
    and ".size(width = grooveWidth, height = grooveHeight)" in v264_wings
    and ".width(DockStudio.islandWidthDp(size).dp)" in v264_wings
    and ".matchParentSize()" in v264_wings
    # matchParentSize is a BoxScope member extension, not a foundation.layout import. The wrong
    # import compiled nowhere: CI caught it as UNRESOLVED_IMPORT, so pin its absence here too.
    and "import androidx.compose.foundation.layout.matchParentSize" not in v264_wings
    and "dock-center-halo" in v264_wings
    # The whole mechanism is gone, not hidden behind a flag.
    and "centerBloomedWidthDp" not in v264_studio
    and "centerBloomedWidthDp" not in v264_wings
    and "CENTER_TOOLTIP_HOLD_MS" not in v264_studio
    and "CENTER_TOOLTIP_HOLD_MS" not in v264_wings
    and "dock-center-tooltip" not in v264_wings
    and "var open by remember" not in v264_wings
    and 'stateDescription = "$spokenState · $reading"' in v264_wings,
)

check(
    "V264 all three controls speak their verb and keep their geometry",
    "combinedClickable(" in v264_wings
    and "enabled = state.pressable" in v264_wings
    and "FilledIconButton(" in v264_wings
    and "enabled = pressable" in v264_shell
    and ".height(82.dp)" in v264_shell
    and "stateDescription" in v264_shell
    and "animateContentSize" not in v264_shell
    # MARBLE_EXPRESSIVE_WAVE_V273 — the working state is the wave ring, and the batch rail is the
    # wave rail: both hold the geometry V264 fixed (the power button's 22 dp box, the island's
    # 26 × 3 dp bar).
    and "MarbleWaveRing(" in v264_wings
    and "MarbleWaveRail(" in v264_wings
    and "class SteadyConnectControlsV264Test" in v264_ui_test
    and "fun theCentreTriggerKeepsEveryTabWhereItWasInAllFivePhases()" in v264_ui_test
    and "getBoundsInRoot()" in v264_ui_test,
)

check(
    "V264 the launcher mark is one faceted prism shared by every icon shape",
    all("MARBLE_PRISM_MARK_V264" in asset for asset in (
        v264_fg, v264_mono, v264_bg, v264_fallback, v264_prism,
        v264_notification, v264_tile
    ))
    and 'android:fillType="evenOdd"' in v264_fg
    and 'android:fillType="evenOdd"' in v264_mono
    and "#FFFFFFFF" in v264_mono
    and "M37,68" in v264_fg
    and "gradientRadius" in v264_bg
    and "@drawable/ic_launcher_monochrome" in v264_adaptive
    # The plate and the M cut-out are the literal same path in all three launcher vectors.
    and len(v264_fg_paths) >= 3
    and v264_fg_paths[1] in v264_mono_paths
    and v264_fg_paths[1] in v264_fallback_paths
    and v264_fg_paths[2] in v264_fallback_paths
    # The status bar and the tile are one alpha-only silhouette, and the very same drawing.
    and 'android:fillType="evenOdd"' in v264_notification
    and "#FFFFFFFF" in v264_notification
    and "strokeWidth" not in v264_notification
    and v264_path.findall(v264_notification) == v264_path.findall(v264_tile),
)

# The new verbs/states are passed to trx() through ConnectControl.actionKey/stateKey, so the V233
# literal scanner over ui/*.kt cannot discover them. Pin them here explicitly: every dynamic key
# must really exist in the dictionary (with a Persian value), and the V249 normalizer must still be
# the single runtime path those keys travel through.
v264_dynamic_keys = (
    "Connect",
    "Cancel connect",
    "Disconnect",
    "Reset",
    "Working\\u2026",
    "Ready",
    "Connecting",
    "Connected",
    "Disconnecting",
    "Blocked",
)
v264_style_hint = "One steady button in the middle of the dock; a long press measures the route"
check(
    "V264 every dynamic connect verb and state has a real Persian sentence",
    all('"%s" to' % key in files["persianLexicon"] for key in v264_dynamic_keys)
    and all('"%s"' % key in v264_model for key in v264_dynamic_keys)
    and all(
        word in files["persianLexicon"]
        for word in ("لغو اتصال", "برگردون به اول", "در حال قطع اتصال", "مسدود")
    )
    # Settings renders the style hint through trx too, so its new promise must be Persian as well.
    and '"%s" to' % v264_style_hint in files["persianLexicon"]
    and 'hint = "%s"' % v264_style_hint in v264_studio
    and "internal fun faTranslate(text: String): String = "
    "PersianOrthography.normalize(faTranslateRaw(text))" in files["persianLexicon"]
    and "trx(state.actionKey)" in v264_wings
    and "trx(state.stateKey)" in v264_wings
    and "trx(ConnectControl.stateKey(phase))" in v264_shell
    and 'trx("Cancel connect")' in files["homeScreen"]
    and 'trx("Reset")' in files["homeScreen"],
)

# assertExists()/assertDoesNotExist() are members of SemanticsNodeInteraction in the pinned Compose
# test artifact; they are NOT top-level functions to import. CI rejected exactly those invented
# imports, so keep them out of every regression test that checks the missing word.
v264_absence_tests = (
    "app/src/test/java/com/marbleng/app/ui/DesignPassV260Test.kt",
    "app/src/test/java/com/marbleng/app/ui/HomeQuietAndCentreMorphV259Test.kt",
    "app/src/test/java/com/marbleng/app/ui/SteadyConnectControlsV264Test.kt",
)
check(
    "V264 the missing-word assertions use the node's own methods, not invented imports",
    all(
        ".assertDoesNotExist()" in (ROOT / path).read_text(encoding="utf-8")
        and "import androidx.compose.ui.test.assertDoesNotExist"
        not in (ROOT / path).read_text(encoding="utf-8")
        and "import androidx.compose.ui.test.assertExists"
        not in (ROOT / path).read_text(encoding="utf-8")
        for path in v264_absence_tests
    ),
)

check(
    "V264 the chapter, the README and the regression tests record the pass",
    "MARBLE_STEADY_CONNECT_V264" in v264_doc
    and "MARBLE_PRISM_MARK_V264" in v264_doc
    and "## ۱. چرا تبها جابهجا میشدند" in v264_doc
    and "## ۴. تست و ناورداها" in v264_doc
    and "STEADY_CONNECT_AND_PRISM_MARK_V264.md" in files["readme"]
    and "SteadyConnectControlsV264Test" in files["readme"],
)

# ---------------------------------------------------------------------------
# MARBLE_LUMEN_DOCK_V265 — the tab bar's Material 3 ripple conforms to the shape
# lines (every press target is clipped to its own outline BEFORE its interaction,
# the rule the Lumen Android reference's DockTab draws), and the bottom bar is
# draggable (a drag holds the lens under the finger and seats it on release),
# pinned for all three connection-widget styles in all three connection states.
# ---------------------------------------------------------------------------
v265_item = read("app/src/main/java/com/marbleng/app/ui/NavigationItemView.kt")
v265_bar = read("app/src/main/java/com/marbleng/app/ui/LiquidLensNavigationBar.kt")
v265_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v265_doc = read("docs/LUMEN_DOCK_V265.md")
v265_ui_test = read("app/src/test/java/com/marbleng/app/ui/LumenDockV265UiTest.kt")

v265_slot_clip = v265_item.find(".clip(RoundedCornerShape(DockStudio.innerRadiusDp(size).dp))")
# Search from the clip onwards: the file's header comment quotes the Lumen reference's own
# `.selectable(...)`, and that quote is not the code.
v265_slot_selectable = (
    v265_item.find(".selectable(", v265_slot_clip) if v265_slot_clip >= 0 else -1
)
v265_island_clip = v265_wings.find(".clip(islandShape)")
v265_island_click = v265_wings.find(".clickable(role = Role.Button)")
v265_groove_clip = v265_wings.find(".clip(grooveShape)")
v265_groove_click = v265_wings.find(".combinedClickable(")

check(
    "V265 the ripple is clipped to every shape before the interaction, and the bar drags",
    "MARBLE_LUMEN_DOCK_V265" in v265_item
    and "MARBLE_LUMEN_DOCK_V265" in v265_bar
    # The slot's press target clips to the one inner corner rule BEFORE selectable, so the
    # Material 3 ripple follows the slot's own outline at every position in the row.
    and 0 <= v265_slot_clip < v265_slot_selectable
    # The row keeps the capsule clip from MARBLE_LUMEN_RIPPLE_CLIP; the wings keep theirs.
    and ".clip(pillClip)" in v265_bar
    and "PillOutlineShape" in v265_bar
    and 0 <= v265_island_clip < v265_island_click
    and 0 <= v265_groove_clip < v265_groove_click
    # The drag holds the lens under the finger through the one lens clamp, and seats on release.
    and "heldLensLeftPx.value = it" in v265_bar
    and "lensLeftFor" in v265_bar
    and "onDragEnd" in v265_bar
    and "heldLensLeftPx.value = null" in v265_bar
    # The chapter, the README link and the regression tests record the pass.
    and "MARBLE_LUMEN_DOCK_V265" in v265_doc
    and "LUMEN_DOCK_V265.md" in files["readme"]
    and "class LumenDockV265UiTest" in v265_ui_test,
)

# MARBLE_LINT_FATAL_LOOPBACK_V267 — release run #375 died at `lintVitalRelease`, not at any
# compile or packaging step: every <domain> in the loopback domain-config was missing the
# `includeSubdomains` attribute, which lint reports as a *fatal* NetworkSecurityConfig error,
# so `assembleRelease` never produced an APK. The semantics were always "these exact hosts",
# so the attribute is now stated explicitly; this guard keeps a future edit from dropping it
# (the release build is the only place the fatality shows up, and only after ~4 minutes of
# native-core preparation).
def _network_security_domains(xml: str) -> list[tuple[str, bool]]:
    """(host, includeSubdomains-stated) for every <domain> in the config."""
    found = []
    # `\b` after "domain" would also match `<domain-config ...>` ("-" is a non-word character),
    # so the tag name is anchored on the closing ">" instead.
    for match in re.finditer(r"<domain(?P<attrs>(?:\s[^>]*)?)>(?P<host>[^<]*)</domain>", xml):
        attrs, host = match.group("attrs"), match.group("host").strip()
        found.append((host, "includeSubdomains" in attrs))
    return found


_security_domains = _network_security_domains(files["security"])
check(
    "cleartext exceptions are loopback-only and lint-clean",
    len(_security_domains) == 3
    and {host for host, _ in _security_domains} == {"localhost", "127.0.0.1", "::1"}
    and all(stated for _, stated in _security_domains),
)
check(
    "the loopback exception stays non-recursive",
    'includeSubdomains="false"' in files["security"]
    and 'includeSubdomains="true"' not in files["security"],
)
# The chapter, the README crown and the regression test that record the pass.
v267_doc = read("docs/LINT_FATAL_LOOPBACK_V267.md")
check(
    "V267 the chapter, the README and the regression test record the pass",
    "MARBLE_LINT_FATAL_LOOPBACK_V267" in v267_doc
    and "lintVitalRelease" in v267_doc
    and "V267 is the chapter before it: `docs/LINT_FATAL_LOOPBACK_V267.md`" in files["readme"]
    and "includeSubdomains" in files["readme"]
    and "SecurityHardeningV265Test" in v267_doc
    # The fatal task itself now runs in this workflow, not only inside assembleRelease.
    and ":app:lintVitalRelease" in files["verify"]
    and "Release lint vitals" in files["verify"],
)

# ---------------------------------------------------------------------------
# MARBLE_RUNNER_DISK_HEADROOM_V268 — release run #377 died inside
# :app:stripReleaseDebugSymbols with "No space left on device": that task is the
# second full copy of ~500 MB of merged native libraries, so it is where a
# filesystem at its limit refuses a write. The build did not fill it — the
# ubuntu-latest image (Ubuntu 26.04, 20261026.180.1) ships three NDKs, eighteen
# Android platforms, eleven .NET SDKs, Homebrew, vcpkg, GHC, Swift, four
# browsers and four JVMs on the same filesystem, none of it reachable from an
# Android release build — so the job now takes that space back.
#
# The order is the invariant: reclaiming after `Set up JDK 17` or after
# `Install Android SDK and NDK` would delete the toolchains the job had just
# installed, and reclaiming after `Prepare all native ABIs` would delete cores
# it had just built. The native scratch, by contrast, is only dead weight once
# jniLibs and the bundled assets exist, so it goes just before the Gradle phase.
# ---------------------------------------------------------------------------
v268_doc = read("docs/RUNNER_DISK_HEADROOM_V268.md")
v268_reclaim = read("scripts/reclaim-runner-disk.sh")
v268_fixture = read("scripts/test-reclaim-runner-disk.sh")


def _occurs_before(text: str, first: str, second: str) -> bool:
    """`first` occurs in `text`, and before `second` does."""
    return (
        first in text
        and second in text
        and text.index(first) < text.index(second)
    )


check(
    "the release job reclaims runner disk before it installs any toolchain",
    "Reclaim runner disk headroom" in files["build"]
    and "scripts/reclaim-runner-disk.sh" in files["build"]
    and _occurs_before(files["build"], "scripts/reclaim-runner-disk.sh", "Set up JDK 17")
    and _occurs_before(files["build"], "scripts/reclaim-runner-disk.sh", "Install Android SDK and NDK")
    and _occurs_before(files["build"], "scripts/reclaim-runner-disk.sh", "Prepare all native ABIs")
    and _occurs_before(
        files["build"],
        "Bundle verified Iran routing assets",
        "Release native scratch before the Gradle phase",
    )
    and _occurs_before(
        files["build"],
        "Release native scratch before the Gradle phase",
        "Build signed release APKs",
    )
    and "go clean -cache" in files["build"]
    # Both SDK pins are read from the Gradle file that owns them; SDK Manager's
    # live listing selects a stable platform package, retries with fresh metadata
    # and verifies android.jar before handing the selection to Gradle.
    # MARBLE_ANDROID_PLATFORM_DIRECTORY_V271 — those pins, the catalog retries and
    # the android.jar verification now live in scripts/install-android-sdk.sh, so
    # the release job cannot grow a second, divergent copy of them.
    and 'bash scripts/install-android-sdk.sh --exec' in files["build"]
    and 'sed -n \'s/^[[:space:]]*val[[:space:]]*compileSdkApi' in files["androidSdk"]
    and 'sed -n \'s/^[[:space:]]*ndkVersion' in files["androidSdk"]
    and '--channel=3 "${packages[@]}"' in files["androidSdk"]
    and 'for attempt in 1 2 3' in files["androidSdk"]
    and 'rm -rf "$HOME/.android/cache"' in files["androidSdk"]
    and '-s "$dir/android.jar"' in files["androidSdk"]
    # A dead release build names its cause in the run itself: #377's step log was
    # unreachable from every diagnostic environment.
    and "Diagnose a failed release build" in files["build"]
    and "No space left on device" in files["build"],
)
check(
    "the reclaimer spares the pins it reads from the build and refuses the rest",
    "app/build.gradle.kts" in v268_reclaim
    and "compileSdk" in v268_reclaim
    and "ndkVersion" in v268_reclaim
    and "refusing to delete the filesystem root" in v268_reclaim
    and "refusing a top-level deletion target" in v268_reclaim
    and "refusing to delete inside the repository" in v268_reclaim
    and "refusing to delete inside the workspace" in v268_reclaim
    and "refusing to delete an Android SDK component" in v268_reclaim
    and "android-${COMPILE_SDK}(\\.[0-9]+)?" in v268_reclaim
    and "required commands still resolve" in v268_reclaim
    # The fixture is what proves those refusals without a runner.
    and "MARBLE_DISK_ROOT" in v268_reclaim
    and "MARBLE_DISK_ROOT" in v268_fixture
    and '"usr/local/lib/android/sdk/platforms/android-$COMPILE_SDK.0"' in v268_fixture
    and "expect_refusal" in v268_fixture,
)
check(
    "V268 the chapter, the README and the offline fixtures record the pass",
    "MARBLE_RUNNER_DISK_HEADROOM_V268" in v268_doc
    and "stripReleaseDebugSymbols" in v268_doc
    and "No space left on device" in v268_doc
    and "V268: `docs/RUNNER_DISK_HEADROOM_V268.md`" in files["readme"]
    and "scripts/test-reclaim-runner-disk.sh" in files["verify"]
    and "Runner disk headroom fixtures" in files["verify"]
    and "test-reclaim-runner-disk.sh" in v268_doc,
)

v269_doc = read("docs/ANDROID_SDK_RESOLUTION_V269.md")
v270_doc = read("docs/ANDROID_SDK_MINOR_PLATFORM_V270.md")
v270_resolver = read("scripts/resolve-android-platform.py")
v270_fixture = read("scripts/test-android-sdk-platform-resolver.sh")
check(
    "V269/V270 resolve stable Android SDK packages and record the release failure",
    "MARBLE_ANDROID_SDK_RESOLUTION_V269" in v269_doc
    and "platforms;android-37" in v269_doc
    and "three attempts" in v269_doc
    and "ndkVersion" in v269_doc
    and "MARBLE_ANDROID_SDK_MINOR_PLATFORM_V270" in v270_doc
    and "android-37.0" in v270_doc
    and "--list --channel=3" in files["androidSdk"]
    and "ANDROID_PLATFORM" in files["build"]
    and "stable_candidates" in v270_resolver
    and "platforms;android-37.0" in v270_fixture
    and "ANDROID_PLATFORM" in files["gradle"]
    and "compileSdk = resolvedCompileSdk" in files["gradle"]
    and "Android SDK platform resolver fixtures" in files["verify"]
    and "scripts/test-android-sdk-platform-resolver.sh" in files["verify"]
    and "android.jar" in files["build"],
)

# ---------------------------------------------------------------------------
# MARBLE_ANDROID_PLATFORM_DIRECTORY_V271 — release run #380 installed
# platforms;android-37.0 and then failed its own verification: the path was
# assembled as "$ANDROID_SDK_ROOT/${platform_package#platforms;}", which is
# $ANDROID_SDK_ROOT/android-37.0, while sdkmanager writes
# $ANDROID_SDK_ROOT/platforms/android-37.0. The download was fine; the check
# could never pass. V270 fixed which package ID to ask for; this fixes where the
# answer lands: the platform is located by reading the filesystem (a non-empty
# android.jar plus the API level in the directory's own source.properties) and
# the directory that passes is what ANDROID_PLATFORM reports to Gradle. Nothing
# joins a package ID onto a path any more — not here, not in the release job.
# ---------------------------------------------------------------------------
v271_doc = read("docs/ANDROID_PLATFORM_DIRECTORY_V271.md")
v271_installer = read("scripts/install-android-sdk.sh")
v271_fixture = read("scripts/test-android-sdk-install.sh")

check(
    "V271 the Android platform is located by evidence, never joined from a package ID",
    # The installer reads the pins from the file that owns them.
    "app/build.gradle.kts" in v271_installer
    and "compileSdkApi" in v271_installer
    and "ndkVersion" in v271_installer
    # It asks the filesystem instead of assuming a layout.
    and "source.properties" in v271_installer
    # The published file carries a DECIMAL API level for a minor-versioned
    # platform (AndroidVersion.ApiLevel=37.0); an integer-only reader rejects a
    # good install, which is what the first hosted run of this change did.
    and "declared_api_matches" in v271_installer
    and "[0-9][0-9]*\\(\\.[0-9][0-9]*\\)" in v271_installer
    and "AndroidVersion.ApiLevel" in v271_installer
    and "android.jar" in v271_installer
    and "basename -- \"$platform_dir\"" in v271_installer
    # Gradle's naming rule: android-<api> or android-<api>.<minor>, nothing else.
    and "android-${api}\\.([0-9]+)$" in v271_installer
    # A directory AGP cannot resolve is refused with its reason, not accepted.
    and "cannot be used: AGP looks for platforms/android-" in v271_installer
    # stdout is the eval contract, so sdkmanager never writes to it.
    and "--channel=3 \"${packages[@]}\" >&2" in v271_installer
    # The release job delegates, and no longer names a platform path or package.
    and "bash scripts/install-android-sdk.sh --exec" in files["build"]
    and "${platform_package#platforms;}" not in files["build"]
    and "platform_dir=\"$ANDROID_SDK_ROOT" not in files["build"]
    and not _code_mentions(files["build"], "platforms;")
    # Every other job that compiles the app installs the same way.
    and "bash scripts/install-android-sdk.sh --exec" in files["verify"]
    and "bash scripts/install-android-sdk.sh --exec" in workflow("marble-cloud-gate.yml")
    and "bash scripts/install-android-sdk.sh --exec" in workflow("update-toolchain.yml"),
)
check(
    "V271 the offline fixtures prove the layout, the landing minor and the refusals",
    "sdkmanager" in v271_fixture
    # MARBLE_SDK_PLATFORM_MINOR_V282 — the layout proven here moved from
    # platforms/android-37.0 to the directory the app's floor resolves to, and the
    # fixture now writes the decimal API level the directory name implies (37.0,
    # 37.2, 37.3) instead of hard-coding `.0` for every one of them.
    and "platforms/android-37.2" in v271_fixture
    and "the bug is back" in v271_fixture
    and 'fail "stdout carried something that is not an assignment' in v271_fixture
    and "other-minor" in v271_fixture
    and "misplaced" in v271_fixture
    # The fixtures write the file the way Google publishes it, decimal and all.
    and "AndroidVersion.ApiLevel=%s" in v271_fixture
    and "scripts/test-android-sdk-install.sh" in files["verify"]
    and "Android SDK install fixtures" in files["verify"]
    and "--self-test" in v271_installer,
)
check(
    "V282 the compileSdk minor is a pin, read by the app and by the SDK installer",
    # The failure this closes: androidx moved its floor to 37.2 while the build's
    # `compileSdk = 37` let the installer prefer android-37.0, and the newer AGP
    # compares the minor. The floor is now declared once, in the Gradle file, and
    # read by the installer with the same reader as the other two pins.
    "val compileSdkMinorPin = 2" in files["gradle"]
    and "compileSdkMinor = resolvedCompileSdkMinor" in files["gradle"]
    and "val resolvedCompileSdkMinor = compileSdkPlatform?.second ?: compileSdkMinorPin"
    in files["gradle"]
    and "compileSdkMinorPin" in files["androidSdk"]
    and 'python3 "$RESOLVER" "$COMPILE_SDK" ${COMPILE_SDK_MINOR:+"$COMPILE_SDK_MINOR"}' \
    in files["androidSdk"]
    # The resolver takes the floor, refuses a catalog that cannot meet it, and
    # keeps the historic order when no floor is declared.
    and "minimum_minor" in v270_resolver
    and "at or above minor" in v270_resolver
    # The fixtures prove both halves, including that the pin is really read.
    and "platforms;android-37.2" in v270_fixture
    and "the declared minor floor selects 37.2" in v270_fixture
    and "compileSdkMinorPin" in v271_fixture
    and "these fixtures describe a 37.2 floor" in v271_fixture
    and "platforms;android-37.2 " in read(
        "scripts/fixtures/android-sdk-platforms-37-minor.txt"
    ),
)

check(
    "V271 the chapter and the README record the resolution",
    "MARBLE_ANDROID_PLATFORM_DIRECTORY_V271" in v271_doc
    and "platforms/android-37.0" in v271_doc
    and "#380" in v271_doc
    and "source.properties" in v271_doc
    # MARBLE_EXPRESSIVE_WAVE_AND_SHADE_DECK_V273 — the crown moves with each pass; what must never
    # move is the link to this one.
    and "docs/ANDROID_PLATFORM_DIRECTORY_V271.md" in files["readme"]
    and "scripts/test-android-sdk-install.sh" in v271_doc,
)

# ---------------------------------------------------------------------------
# MARBLE_EXPRESSIVE_WAVE_AND_SHADE_DECK_V273 — four reports, four broken
# contracts. The wave is the app's only progress idiom and is inscribed in the
# exact frame it is drawn in; the council measures censorship instead of
# guessing at it; the Servers page prints a subscription's plan; and the
# shade's route control is a deck whose budget includes its own chrome.
# ---------------------------------------------------------------------------
# MARBLE_DATAPATH_STOP_ACK_V274 + MARBLE_PERSIAN_CALENDAR_TRUTH_V275 — the newest passes.
v274_policy = read("app/src/main/java/com/marbleng/app/core/DatapathLifecyclePolicy.kt")
v274_test = read("app/src/test/java/com/marbleng/app/core/DatapathStopAckV274Test.kt")
v274_doc = read("docs/DATAPATH_STOP_ACK_V274.md")
v273_wave = read("app/src/main/java/com/marbleng/app/ui/MarbleWave.kt")
v273_deck = read("app/src/main/java/com/marbleng/app/core/ShadeDeck.kt")
v273_council = read("app/src/main/java/com/marbleng/app/core/NetworkCouncil.kt")
v273_scanner = read("app/src/main/java/com/marbleng/app/core/NetworkScanner.kt")
v273_plan = read("app/src/main/java/com/marbleng/app/model/PlanStatus.kt")
v273_cards = read("app/src/main/java/com/marbleng/app/ui/MarblePlanCards.kt")
v273_servers = read("app/src/main/java/com/marbleng/app/ui/ServersScreen.kt")
v273_socks = read("app/src/main/java/com/marbleng/app/core/SocksHttpClient.kt")
v273_doc = read("docs/EXPRESSIVE_WAVE_AND_SHADE_DECK_V273.md")
v273_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v273_wave_test = read("app/src/test/java/com/marbleng/app/ui/MarbleWaveFrameV273Test.kt")
v273_council_test = read("app/src/test/java/com/marbleng/app/core/NetworkCouncilV273Test.kt")
v273_plan_test = read("app/src/test/java/com/marbleng/app/model/SubscriptionPlanV273Test.kt")
v273_deck_test = read("app/src/test/java/com/marbleng/app/core/ShadeDeckV273Test.kt")

check(
    "V273 the Expressive wave is the only progress idiom and it is clipped to its own frame",
    "MARBLE_EXPRESSIVE_WAVE_V273" in v273_wave
    and "object MarbleWaveBounds" in v273_wave
    and "fun trackDp(requested: Float): Float" in v273_wave
    and "fun strokeDp(trackDp: Float): Float" in v273_wave
    and "fun wavelengthDp(widthDp: Float, trackDp: Float): Float" in v273_wave
    and "const val AMPLITUDE: Float = 1f" in v273_wave
    and v273_wave.count("clipToBounds()") == 4
    # The four primitives, and no fifth way to say "working".
    and all(
        f"internal fun {name}(" in v273_wave
        for name in ("MarbleWaveProgressIndicator", "MarbleWaveActivity", "MarbleWaveRing", "MarbleWaveRail")
    )
    # The retired idioms must not come back anywhere in the product.
    and all(
        "LoadingIndicator(" not in source
        and "LinearProgressIndicator(" not in source
        and "CircularProgressIndicator(" not in source
        for name, source in files.items()
        if name not in ("wave",)
    )
    and "MarbleWaveRail(" in v273_cards
    and "MarbleWaveRail(" in v273_wings
    and "MarbleWaveRing(" in v273_wings
    and "MarbleWaveRing(" in files["homeScreen"],
)

check(
    "V273 the verdict of the filtration lab is measured, derived, and it moves the plan",
    "MARBLE_FILTER_LAB_V273" in v273_council
    and "data class FilterEvidence(" in v273_council
    and "enum class FilterVerdict(val label: String)" in v273_council
    and "val sniFiltering: Boolean" in v273_council
    and "val completionFraction: Double" in v273_council
    and "val verdict: FilterVerdict" in v273_council
    and 'TlsTarget("telegram.org", routinelyFiltered = true)' in v273_scanner
    and 'TlsTarget("www.gstatic.com")' in v273_scanner
    and "fun probeTlsMatrix(): List<NetworkCouncil.TlsProbe>" in v273_scanner
    and "fun probeDnsNames(servers: List<String>): List<NetworkCouncil.DnsNameCheck>" in v273_scanner
    and "fun probeBlockPages(): List<NetworkCouncil.BlockPageProbe>" in v273_scanner
    and "internal fun classifyTlsFailure(error: Throwable): NetworkCouncil.TlsOutcome" in v273_scanner
    # The seat reads the lab, and the score is the measured completion rate.
    and "labFiltered -> FragmentStrategy.FULL" in v273_council
    and "labFiltered -> CouncilSeverity.CRITICAL" in v273_council
    and "val completion = 100.0 * filter.completionFraction" in v273_council
    and "httpsTargets = tls.map { probe ->" in v273_scanner,
)

check(
    "V273 the Servers page prints a subscription plan, from headers both transports keep",
    "MARBLE_SERVER_PLAN_V273" in v273_cards
    and "internal fun ServerPlanStrip(" in v273_cards
    and "fun summarize(" in v273_plan
    and "data class Summary(" in v273_plan
    and "const val UNKNOWN_QUOTA: String" in v273_plan
    and "const val UNKNOWN_PLAN_HINT: String" in v273_plan
    # The strip belongs to the column that owns the title, not to a sibling row.
    and "ServerPlanStrip(" in v273_servers
    and "PlanStatus.summarize(" in v273_servers
    and "MARBLE_SERVER_PLAN_V273" in v273_servers
    and v273_servers.count("ServerPlanStrip(") == 1
    # The data: headers over both transports, and a body-only fetch cannot zero a plan.
    and "data class TextResponse(" in v273_socks
    and "fun getTextUrlResponse(" in v273_socks
    and "SUBSCRIPTION_USERINFO_HEADER" in files["repo"]
    and "uploadBytes = meta?.upload ?: current.uploadBytes" in files["repo"]
    and "text = SocksHttpClient.getTextUrl(" not in files["repo"]
    and "fun notificationSourcePlans(): Map<String, String>" in files["repo"],
)

check(
    "V273 the shade's deck keeps a hard row budget and makes every route reachable",
    "MARBLE_SHADE_DECK_V273" in v273_deck
    and "enum class ShadeFloor(val id: String)" in v273_deck
    and "const val MAX_ROWS: Int = 8" in v273_deck
    and "fun chromeRows(" in v273_deck
    and "fun reachableRouteIds(" in v273_deck
    and "const val VERB_SOURCE_PREFIX: String = \"source:\"" in v273_deck
    and "fun chromeRows(" in v273_deck
    # The service applies every verb, and opening a subscription dials nothing.
    and "ShadeDeck.isSourceVerb(verb) -> {" in files["vpn"]
    and "repo.openShadeRouteSource(sourceId)" in files["vpn"]
    and "verb == NotificationRoutePicker.CONTROL_NEXT -> repo.cycleShadeRoutePage()" in files["vpn"]
    and "fun cycleShadeRoutePage()" in files["repo"]
    and "fun openShadeRouteSource(sourceId: String)" in files["repo"]
    and "routeSourcePlans = if (" in files["vpn"]
    and "sourcePlans = state.routeSourcePlans" in files["notifier"],
)

check(
    "V273 the chapter, the four host-JVM tests and the README record the pass",
    "# MARBLE_EXPRESSIVE_WAVE_AND_SHADE_DECK_V273" in v273_doc
    and "## ۱. موج" in v273_doc
    and "## ۵. جدول اجرا" in v273_doc
    and "## ۶. تست" in v273_doc
    and "## ۷. آنچه عمداً انجام نشد" in v273_doc
    and "V273: `docs/EXPRESSIVE_WAVE_AND_SHADE_DECK_V273.md`" in files["readme"]
    and "V274: `docs/DATAPATH_STOP_ACK_V274.md`" in files["readme"]
    and "class MarbleWaveFrameV273Test" in v273_wave_test
    and "class NetworkCouncilV273Test" in v273_council_test
    and "class SubscriptionPlanV273Test" in v273_plan_test
    and "class ShadeDeckV273Test" in v273_deck_test,
)

# ---------------------------------------------------------------------------
# MARBLE_AUTO_RELEASE_V278 — a merge chooses its own version and builds a draft; the debug
# report stops replaying old core logs; HEV sessions get stack headroom.
v278_auto = read(".github/workflows/auto-release.yml")
v278_plan = read("scripts/auto-release-plan.sh")
v278_fixture = read("scripts/test-auto-release-plan.sh")
v278_doc = read("docs/AUTO_RELEASE_AND_CRASH_TRUTH_V278.md")
v278_mirror = read("app/src/main/java/com/marbleng/app/core/NativeLogMirror.kt")
v278_gate = read("app/src/main/java/com/marbleng/app/core/RecentKeyGate.kt")
v278_threads = read("app/src/main/java/com/marbleng/app/core/NamedThreads.kt")
v278_hev = read("app/src/main/java/com/marbleng/app/core/HevTunnelPolicy.kt")
v278_test = read("app/src/test/java/com/marbleng/app/core/DiagnosticsTruthV278Test.kt")

check(
    "V278 every merge to main plans a version and dispatches the signed draft build",
    "MARBLE_AUTO_RELEASE_V278" in v278_auto
    and re.search(r"on:\n  push:\n    branches:\n      - main\n", v278_auto) is not None
    and "bash scripts/auto-release-plan.sh" in v278_auto
    and "gh workflow run build.yml --ref main" in v278_auto
    and '"version_name=$VERSION_NAME"' in v278_auto
    and '"version_code=$VERSION_CODE"' in v278_auto
    and "gh run watch" in v278_auto
    and "group: marbleng-auto-release" in v278_auto
    and "cancel-in-progress: false" in v278_auto
    and "actions: write" in v278_auto
    and "contents: write" not in v278_auto
    and "gh release" not in v278_auto
    and "draft" in v278_auto,
)
check(
    "V278 the version rule is change-weighted, carried decimally and never moves a code back",
    "MARBLE_AUTO_RELEASE_V278" in v278_plan
    and "MARBLE_RELEASE_MINOR_LINES:-3000" in v278_plan
    and "MARBLE_RELEASE_MAJOR_LINES:-20000" in v278_plan
    and "git diff --numstat" in v278_plan
    and "':(exclude)docs'" in v278_plan
    and "':(exclude)app/src/test'" in v278_plan
    and "if (( patch > 9 ))" in v278_plan
    and "version_code=$((previous_code + 1))" in v278_plan
    and "code_ceiling=2100000000" in v278_plan
    and "gh release" not in v278_plan
    and "git push" not in v278_plan
    and "scripts/test-auto-release-plan.sh" in files["verify"]
    and "expect carry" in v278_fixture
    and "monotonic code" in v278_fixture,
)
check(
    "V278 a debug session's live stream starts at the end of the cores' existing logs",
    "MARBLE_LIVE_STREAM_TRUTH_V278" in v278_mirror
    and "fun sessionStartOffset" in v278_mirror
    and "fun resumeOffset" in v278_mirror
    and "fun printableRuns" in v278_mirror
    and "primeNativeLogOffsets()" in files["diag"]
    and files["diag"].find("primeNativeLogOffsets()") < files["diag"].find('writeExternal("=== LIVE STREAM ===")')
    and "native-log-backlog-skipped" in files["diag"]
    and "NativeLogMirror.resumeOffset(watchedOffsets[key], length)" in files["diag"]
    and "NativeLogMirror.printableRuns(raw)" in files["diag"]
    and "var offset = watchedOffsets[key] ?: 0L" not in files["diag"],
)
check(
    "V278 HEV session stacks have headroom and the datapath thread has a name",
    "MARBLE_HEV_STACK_HEADROOM_V278" in v278_hev
    and integer_constant(v278_hev, "TASK_STACK_SIZE_64BIT") >= 2 * integer_constant(v278_hev, "TASK_STACK_SIZE")
    and integer_constant(v278_hev, "TASK_STACK_SIZE_32BIT") > integer_constant(v278_hev, "TASK_STACK_SIZE")
    and 'add("  task-stack-size: $taskStackSize")' in v278_hev
    and "taskStackSize = HevTunnelPolicy.taskStackSize(android.os.Process.is64Bit())" in files["vpn"]
    and 'NamedThreads.factory("marble-vpn-data")' in files["vpn"]
    and "private val connectionWorker = Executors.newSingleThreadExecutor()" not in files["vpn"]
    and "fun census" in v278_threads
    and "stopDatapath(oldSession)" in files["vpn"],
)
check(
    "V278 start-up work is entered once and the pass is documented and tested",
    "MARBLE_STARTUP_DEDUP_V278" in v278_gate
    and files["repo"].count("startupGate.tryEnter(") == 2
    and "check-deferred-offline" in files["repo"]
    and "class DiagnosticsTruthV278Test" in v278_test
    and "MARBLE_AUTO_RELEASE_V278" in v278_doc
    and "MARBLE_HEV_STACK_HEADROOM_V278" in v278_doc
    and "V278: `docs/AUTO_RELEASE_AND_CRASH_TRUTH_V278.md`" in files["readme"]
    and "MARBLE_AUTO_RELEASE_V278" in files["readme"],
)

# V279 — connected motion, filled navigation, live backdrop sampling and adaptive shade actions.
v279_pulse = read("app/src/main/java/com/marbleng/app/model/ConnectPulse.kt")
v279_glyph = read("app/src/main/java/com/marbleng/app/ui/MarbleGlyphArt.kt")
v279_nav = read("app/src/main/java/com/marbleng/app/ui/NavigationItemView.kt")
v279_app = read("app/src/main/java/com/marbleng/app/ui/MarbleApp.kt")
v279_bar = read("app/src/main/java/com/marbleng/app/ui/LiquidLensNavigationBar.kt")
v279_backdrop = read("app/src/main/java/com/marbleng/app/ui/MarbleDockBackdrop.kt")
v279_dock = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v279_home_shell = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveShell.kt")
v279_notification = read("app/src/main/java/com/marbleng/app/core/TunnelNotificationView.kt")
v279_notifier = read("app/src/main/java/com/marbleng/app/core/SmartNotifier.kt")
v279_service = read("app/src/main/java/com/marbleng/app/vpn/MarbleVpnService.kt")
v279_repo = read("app/src/main/java/com/marbleng/app/AppRepository.kt")
v279_layout = read("app/src/main/res/layout/notification_tunnel.xml")
v279_layout_rtl = read("app/src/main/res/layout/notification_tunnel_rtl.xml")
v279_model_test = read("app/src/test/java/com/marbleng/app/model/ConnectPulseV279Test.kt")
v279_notif_test = read("app/src/test/java/com/marbleng/app/core/NotificationPickerLayoutTest.kt")
v279_doc = read("docs/HARMONY_AND_SHADE_V279.md")

check(
    "V279 selected destinations fill their glyphs without changing the dock geometry",
    "drawSolidMarbleGlyph" in v279_glyph
    and "fill: Float = 0f" in v279_glyph
    and "fill = glyphFill" in v279_nav
    and "fill = if (isSelected) 1f else 0f" in v279_app,
)
check(
    "V279 the lens samples a live page and pauses during scrolling or wide-rail mode",
    "rememberGraphicsLayer()" in v279_backdrop
    and "BlurEffect" in v279_backdrop
    and "BACKDROP_BLUR_RADIUS_PX" in v279_backdrop
    and "dockBackdrop.capture()" in v279_app
    and "!wide && !contentScrolling" in v279_app
    and "backdropSource.draw" in v279_bar,
)
check(
    "V279 connected controls breathe only in the connected phase and keep fixed bounds",
    "PERIOD_MS: Int = 2_400" in v279_pulse
    and "phase == ConnectPhase.CONNECTED && loops" in v279_pulse
    and "ConnectPulse.active" in v279_dock
    and 'testTag("dock-power-halo")' in v279_dock
    and 'testTag("home-connect-pulse")' in v279_home_shell
    and "class ConnectPulseV279Test" in v279_model_test,
)
check(
    "V279 quick actions respect the route deck and refresh when visible settings change",
    "notif_quick_actions" in v279_layout
    and "notif_quick_actions" in v279_layout_rtl
    and "picker.isEmpty()" in v279_notification
    and "TunnelShadeActions" in v279_notifier
    and "signature(language, themeSource().id)" in v279_notifier
    and "ACTION_REFRESH_NOTIFICATION" in v279_service
    and "shadePresentationChanged" in v279_repo
    and "expandedTunnelOffersThemedActionsOnlyWhenRouteDeckIsAbsent" in v279_notif_test
    and all(f"notif_chip_bg_{theme}.xml" in " ".join(
        str(path) for path in (ROOT / "app/src/main/res/drawable").glob(f"notif_chip_bg_{theme}.xml")
    ) for theme in ("brand", "teal", "amber", "rose", "slate", "violet")),
)
check(
    "V279 the harmony chapter, README crown and regression tests are recorded",
    "MARBLE_HARMONY_V279" in v279_pulse
    and "MARBLE_HARMONY_V279" in v279_doc
    and "V279: `docs/HARMONY_AND_SHADE_V279.md`" in files["readme"]
    and "class ConnectPulseV279Test" in v279_model_test
    and "expandedTunnelOffersThemedActionsOnlyWhenRouteDeckIsAbsent" in v279_notif_test,
)

# ---------------------------------------------------------------------------------------------
# MARBLE_ONE_LANGUAGE_V281 — one design language: the scales, the tone table, one component per
# role, and a gate that runs the conformance tool over this very tree before declaring the pass
# internally consistent.
# ---------------------------------------------------------------------------------------------
v281_tokens = read("app/src/main/java/com/marbleng/app/ui/theme/MarbleTokens.kt")
v281_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")
v281_grid = read("app/src/main/java/com/marbleng/app/ui/AddServerGrid.kt")
v281_gate = read("tools/design-system-conformance.py")
v281_doc = read("docs/ONE_LANGUAGE_V281.md")
v281_test = read("app/src/test/java/com/marbleng/app/ui/OneLanguageV281Test.kt")
v281_verify = workflow("verify.yml")

check(
    "V281 every screen is drawn from one scale: shape, space, alpha, elevation",
    all(
        f"object {name}" in v281_tokens
        for name in (
            "MarbleSpace", "MarbleRadius", "MarbleWash", "MarbleVeil", "MarbleElevation",
            "MarbleGrid", "MarbleMeasure", "MarbleStatSpec", "MarbleLevelSpec",
            "MarbleSkeletonSpec",
        )
    )
    and "enum class MarbleSelectionRung" in v281_tokens
    and "enum class MarbleTone" in v281_tokens
    and "val SCALE: List<Int>" in v281_tokens
    and "val LADDER: List<Int>" in v281_tokens
    and "val SCALE: List<Float>" in v281_tokens
    # One rounding rule for every scale, and it resolves a tie upwards.
    and "private fun nearestRung(scale: List<Int>, value: Int)" in v281_tokens
    and "private fun nearestRung(scale: List<Float>, value: Float)" in v281_tokens
    and "fun snapUp(value: Int)" in v281_tokens
    and "const val TOUCH_MIN_DP: Int = 48" in v281_tokens,
)

check(
    "V281 one verdict table decides every colour the product prints",
    all(
        f"fun {name}(" in v281_tokens
        for name in (
            "marbleToneColor", "marbleOnToneColor", "marbleToneContainer",
            "marbleOnToneContainer", "marbleToneOfScore", "marbleToneOfFraction",
        )
    )
    and "fun ColorScheme.toneColor(" in v281_tokens
    and "fun ColorScheme.onToneColor(" in v281_tokens
    and "fun ColorScheme.toneContainer(" in v281_tokens
    and "fun connectPhaseTone(phase: ConnectPhase)" in files["uiFormatters"]
    and "fun heroTone(tone: HeroTone)" in files["uiFormatters"]
    # The pill, the hero stage, the hero state light, the log capsule, the IP headline and the
    # dock dot read the same table; precedence stays in the model, where V264 already tested it.
    and all(
        "connectPhaseTone(" in files[key]
        for key in ("shellUi", "homeHeroUi", "ipIdentityScreen", "marbleApp")
    )
    and "working -> colors.tertiaryContainer" not in files["homeHeroUi"]
    and "connectPhaseTone(" not in files["models"],
)

check(
    "V281 one component per role and every retired duplicate delegates to the kit",
    all(
        f"fun {name}(" in files["marbleComponents"]
        for name in (
            "MarbleStatTile", "MarbleMetricRow", "MarbleSkeleton", "MarbleLevelBars",
            "MarbleSlider", "MarbleSwitch", "MarbleAlertDialog", "MarbleCard",
            "MarbleBottomSheet", "MarbleIconButton",
        )
    )
    # The second icon button is gone; the morph it was built from stays with the polygon family.
    and "fun MarbleExpressiveIconButton(" not in v281_surfaces
    and "fun marbleMorphingShape(" in v281_surfaces
    and "MarbleStatTile(" in files["jitterSettingsPage"]
    and "MarbleStatTile(" in files["settingsSystem"]
    and "MarbleStatTile(" in files["serversScreen"]
    and "MarbleMetricRow(" in files["councilPage"]
    and "MarbleLevelBars(" in files["serversScreen"]
    and "MarbleSkeleton(" in files["ipIdentityScreen"]
    and "MarbleSkeleton(" in files["serversScreen"]
    and "MarbleAlertDialog(" in files["permissions"]
    and "MarbleBottomSheet(" in files["shellUi"]
    and "MarbleCard(" in v281_grid
    and "MarbleSlider(" in files["settingsAppearance"]
    and "MarbleSwitch(" in files["settingsAppearance"]
    # One sweep home; Sort & Filter does not repeat measurement or scan actions.
    and files["serversScreen"].count('item(key = "servers-test-strip")') == 1
    and 'trx("Measure every server")' not in files["serversScreen"]
    and 'trx("Ping controls")' not in files["serversScreen"]
    # The rail and the dock read one identity instead of two copies of the same tables.
    and files["marbleApp"].count("fun accentFor(tab: MarbleRootTab)") == 1
    and "rememberMarbleChromeIdentity(" in files["marbleApp"],
)

# The gate is not a document: it runs here, over this tree, before the pass calls itself consistent.
_v281_spec = importlib.util.spec_from_file_location(
    "design_system_conformance", ROOT / "tools" / "design-system-conformance.py"
)
v281_conformance = importlib.util.module_from_spec(_v281_spec)
_v281_spec.loader.exec_module(v281_conformance)
_v281_violations: list = []
_v281_ladders = v281_conformance.check_scales(_v281_violations)
v281_conformance.check_shape(_v281_ladders, _v281_violations)
v281_conformance.check_space(_v281_ladders, _v281_violations)
v281_conformance.check_alpha(_v281_ladders, _v281_violations)
v281_conformance.check_kit_ownership(_v281_violations)
v281_conformance.check_delegations(_v281_violations)
v281_conformance.check_kit_is_single(_v281_violations)
v281_conformance.check_tone_layer(_v281_violations)
for _v281_item in _v281_violations:
    print(f"[design-system-conformance] {_v281_item}")

check(
    "V281 the design-system conformance gate passes on this tree and runs in CI",
    not _v281_violations
    and _code_mentions(v281_verify, "python3 tools/design-system-conformance.py")
    and "def check_kit_ownership(" in v281_gate
    and "def check_tone_layer(" in v281_gate,
)

check(
    "V281 the one-language chapter, README crown and regression test are recorded",
    "MARBLE_ONE_LANGUAGE_V281" in files["marbleComponents"]
    and "MARBLE_ONE_LANGUAGE_V281" in v281_doc
    and "V281: `docs/ONE_LANGUAGE_V281.md`" in files["readme"]
    and "class OneLanguageV281Test" in v281_test
    and "everyToneResolvesToExactlyOneColourRole" in v281_test
    and "theConnectionVerdictIsOneTableEverywhere" in v281_test
    and "noRawMaterialControlSurvivesOutsideItsOwner" in v281_test,
)

# ---------------------------------------------------------------------------
# MARBLE_POLISH_V282 — the reported visual defects, fixed where they were measured.
# ---------------------------------------------------------------------------
v282_doc = read("docs/POLISH_V282.md")
v282_test = read("app/src/test/java/com/marbleng/app/ui/PolishV282Test.kt")
v282_tokens = read("app/src/main/java/com/marbleng/app/ui/theme/MarbleTokens.kt")
v282_type = read("app/src/main/java/com/marbleng/app/ui/theme/MarbleType.kt")
v282_hero = read("app/src/main/java/com/marbleng/app/ui/MarbleHomeHero.kt")
v282_intake = read("app/src/main/java/com/marbleng/app/ui/AddServerGrid.kt")
v282_settings = read("app/src/main/java/com/marbleng/app/ui/SettingsScreen.kt")
v282_deck = read("app/src/main/java/com/marbleng/app/core/ServersDeck.kt")
v282_surfaces = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveSurfaces.kt")

check(
    "V282 one tabular voice, resolved per string instead of assumed",
    # The bug: `FontFamily.Monospace` on a Persian sentence, a Persian digit or a `·` fell back to a
    # second font inside one line. The rule now has one home and one test.
    "fun marbleTabularSafe(" in v282_type
    and "fun marbleNumericFamily(" in v282_type
    and "TABULAR_SAFE" in v282_type
    and "marbleNumericFamily(value)" in files["homeScreen"]
    and "marbleNumericFamily(metric.value + metric.unit)" in v282_hero
    and "class PolishV282Test" in v282_test
    and "fun onlyAsciiAndDigitsMayBeSetInTheMonospaceFace()" in v282_test
    and "fun theResolverKeepsTheNumberAndDropsTheFallback()" in v282_test
    # CI corrected this once: the middle dot *is* in the monospace face, so the rule keeps it and
    # the test says so. The pin is that the dot stays allowed, not that it is rejected.
    and 'assertTrue("a middle dot is drawn by the face", marbleTabularSafe("Full TUN · Xray"))'
    in v282_test,
)

check(
    "V282 an action column stacks its verbs, so a new one is never drawn under an old one",
    # The reported bug this closed: the column was a `Box`, and V282 put a measurement target beside
    # the overflow in both the group header and the source card, so the newer verb sat *under* the
    # older one and a thumb could not reach it. One component, one direction, both call sites read it.
    "internal fun MarbleActionColumn(" in v282_surfaces
    and "verticalArrangement = Arrangement.spacedBy(MarbleSpace.XS.dp, Alignment.CenterVertically)"
    in v282_surfaces
    and "    Column(\n        modifier = modifier\n            .width(MarbleSpec.HEADER_ACTION_SIZE_DP.dp)"
    in v282_surfaces
    # The header states how many verbs it draws, and the model owns the height that needs.
    and "ServersDeck.groupHeaderHeightDp(if (sub != null) 2 else 1).dp" in files["serversScreen"]
    and "ServersDeck.libraryCardHeightDp(if (card.subscription != null) 2 else 1).dp" in files["serversScreen"]
    and "fun groupHeaderHeightDp(actionCount: Int): Int" in v282_deck
    and "fun libraryCardHeightDp(actionCount: Int): Int" in v282_deck
    and "fun aHeadersTestAndItsOverflowAreTwoPlacesNotOne()" in v282_test
    and "fun bothActionColumnsFitTheRoomTheirBoxReserves()" in v282_test
    and "fun aHeaderAndACardReserveRoomForEveryVerbTheyDraw()" in v282_test,
)

check(
    "V282 the ping column is one width in every state, and the row never slices a name",
    # Fixed capsule width, end-aligned digits, waiting drawn *inside* the same box, two-line transport.
    "const val PING_CAPSULE_WIDTH_DP: Int = 76" in v282_deck
    and "ServersDeck.PING_CAPSULE_WIDTH_DP.dp" in files["serversScreen"]
    and "textAlign = TextAlign.End" in files["serversScreen"]
    and "marbleNumericFamily" not in files["serversScreen"]
    and "maxLines = 2," in files["serversScreen"]
    # The RTL flag fan is direction-free: no signed offset, and stacking is explicit.
    and "if (isRtl) -1f else 1f" not in files["serversScreen"]
    and ".zIndex((codes.size - index).toFloat())" in files["serversScreen"]
    and "fun thePingCapsuleIsOneFixedWidthAndEndsOnOneEdge()" in v282_test
    # A single node is measured from the reading it already prints: one tap, and no 32dp target.
    and "onPing: (() -> Unit)? = null" in files["serversScreen"]
    and "runServerMenu(profile, ServerMenuAction.PING)" in files["serversScreen"]
    and "fun theRowMeasuresItselfFromTheReadingItPrints()" in v282_test,
)

check(
    "V284 the page has one source selector and the sources sheet is management-only",
    "internal fun ServersLibrarySheetContent(" in files["serversScreen"]
    and "MarbleSectionHeader(title = trx(\"Your libraries\"))" in files["serversScreen"]
    # The page's inline selector is the one choice control; manager cards cannot select again.
    and 'item(key = "servers-source-picker")' in files["serversScreen"]
    and "selectable = false," in files["serversScreen"]
    and "onPingSource = { sourceId -> repo.testSource(sourceId) }" in files["serversScreen"]
    and 'testTag("server-source-test-" + card.id)' in files["serversScreen"]
    # The group header's own test target, in the column that was already reserved for it.
    and 'testTag("server-group-test-${bucket.id}")' in files["serversScreen"]
    and "repo.probeCurrentName" in files["serversScreen"]
    # The *summary pill row* stays retired: the sheet never draws a second picker beside the cards.
    and "private fun LibrarySummaryPill(" not in files["serversScreen"]
    and "fun sourceManagerCardsAreNotASecondSubscriptionSelector()" in v282_test
    and "fun oneTapOnACardsTestMeasuresThatSourceAndConnectsToNothing()" in v282_test
    and "fun everyCardKeepsItsActionColumnWhateverItHolds()" in v282_test,
)

check(
    "V282 the page leads with a labelled sweep and keeps Auto-Select on the hold",
    "internal fun ServersTestPill(" in files["serversScreen"]
    and 'testTag("servers-test-all")' in files["serversScreen"]
    # The pill owns a whole row of its own: the first draft put it inside the search line and
    # squeezed the field to 96dp on a 360dp phone, which is the cramped row it was meant to replace.
    and 'item(key = "servers-test-strip")' in files["serversScreen"]
    # The sheet's own 48dp target for a source with no manager, and a column drawn even then.
    and 'testTag("server-source-test-" + card.id)' in files["serversScreen"]
    and "onLongClick = {" in files["serversScreen"]
    and "onAutoSelect = {" in files["serversScreen"]
    and "repo.testSource(repo.librarySourceFilter)" in files["serversScreen"]
    and "fun theSweepIsALabelledTargetThatCountsAndStops()" in v282_test
    and "fun whileASweepRunsThePillBecomesItsOwnStopAndPrintsItsProgress()" in v282_test,
)

check(
    "V282 Home prints its four facts once, on two real tonal steps",
    # The duplicate pair and the tile that framed it are gone; the section is the route alone.
    "HomeMetricBentoTile(" not in files["homeScreen"]
    and "visible = widgets.showRouteCard," in files["homeScreen"]
    and "showIpBox" not in files["homeScreen"]
    and "HomeTelemetryCard(" in files["homeScreen"]
    # The IP tab is still reachable from Home — through the hero's EXIT cell, which is where the
    # address it opens is actually printed.
    and "HeroMetricKind.EXIT -> onOpenIpPage()" in files["homeScreen"]
    # The two standalone plates are a tonal lift now, not the page surface at 38 % (a hole on dark).
    and "colors.surface.copy(alpha = MarbleVeil.GHOST)" not in v282_hero
    and "surfaceContainerHigh.copy(alpha = MarbleVeil.QUIET)" in v282_hero
    # The flexible half of the hero's caption line is the overline, so the engine pill keeps its word
    # instead of being clipped to `sing…`.
    and "modifier = Modifier.weight(1f, fill = false)," in v282_hero
    # Ping has one numeric home: the hero grid. Other probes are actions only.
    and "fun HomeProbeCapsule(" in files["homeScreen"]
    and "fun homePrintsPingOnlyInItsHeroMetricGrid()" in v282_test
    and "onTriggerPing" not in files["homeScreen"],
)

check(
    "V282 the remaining pages: one hit ring, one quiet offer, one button without an outline",
    # 48dp ring around the 18/10dp selection mark.
    ".size(MarbleSpec.HEADER_ACTION_SIZE_DP.dp)" in v282_settings
    and "Role.RadioButton" in v282_settings
    # The clipboard offer is a wash of its ink, not the brightest slab on the intake sheet.
    and "colors.secondary.copy(alpha = MarbleWash.SOFT)" in v282_intake
    and "colors.onSecondaryContainer" not in v282_intake
    # The product has no outlines; SECONDARY is tonal.
    and "MarbleButtonStyle.SECONDARY -> FilledTonalButton(" in files["marbleComponents"]
    and "import androidx.compose.material3.OutlinedButton" not in files["marbleComponents"]
    and "fun theQuietButtonIsTonalSoTheProductHasNoOutlineLeft()" in v282_test,
)

check(
    "V282 the last raw tokens: one ground per plate, one selection colour for both navigations",
    # The plan plate stacked the page surface at 55 % under a container at 55 %: on a dark theme the
    # first layer is a hole and the second paints over it. One tonal ground, drawn once.
    (
        "colors.surfaceContainerHigh)\n            .background(tones.plum.container.copy(alpha = MarbleWash.SOFT))"
        in read("app/src/main/java/com/marbleng/app/ui/MarblePlanCards.kt")
    )
    # The selected row's slab was the raw light-theme secondary container at 38 %.
    and "lerp(colors.surfaceContainerLow, colors.primary, MarbleWash.SOFT)" in files["serversScreen"]
    and "colors.secondaryContainer.copy(alpha = MarbleVeil.GHOST)" not in files["serversScreen"]
    # The header's two badged controls used the same raw light token; they use the tone layer now.
    and "colors.tertiaryContainer" in files["serversScreen"]
    and "colors.secondaryContainer" not in files["serversScreen"]
    # The wide rail painted its selected tab with a raw token while the dock painted the same state
    # with the tab's accent; one state, one colour now.
    and "indicatorColor = accent.copy(alpha = MarbleWash.TINT)" in read(
        "app/src/main/java/com/marbleng/app/ui/MarbleApp.kt"
    )
    # The routing page's only outlined card is a kit card.
    and "borderColor = colors.success.copy(alpha = MarbleVeil.GHOST)" not in read(
        "app/src/main/java/com/marbleng/app/ui/SettingsRoutingPages.kt"
    )
    # The QR keeps its literal near-black-on-white contrast — a camera reads it — and says so.
    and "color = Color(0xFF1C1C1E)," in files["serversScreen"]
    and "a QR that fails to scan on a" in files["serversScreen"],
)

check(
    "V282 the 18dp rung exists, the chapter is crowned and the lexicon still answers",
    "const val PROSE: Int = 18" in v282_tokens
    # The rung changed a *behaviour* (`nearest(18)` used to snap to 20), so V281's pin moved with it
    # instead of becoming a stale assertion.
    and "assertEquals(MarbleSpace.PROSE, MarbleSpace.nearest(18))" in read(
        "app/src/test/java/com/marbleng/app/ui/OneLanguageV281Test.kt"
    )
    and "object MarbleSpace" in v282_tokens
    and "MARBLE_POLISH_V282" in files["serversScreen"]
    and "MARBLE_POLISH_V282" in files["homeScreen"]
    and "MARBLE_POLISH_V282" in v282_doc
    and "V282: `docs/POLISH_V282.md`" in files["readme"]
    and "is the newest chapter" in files["readme"]
    and '"Test all" to "' in files["persianLexicon"]
    and '"Choose a source" to "' in files["persianLexicon"]
    and '"No route yet" to "' in files["persianLexicon"],
)

# ---------------------------------------------------------------------------
# MARBLE_ZEN_HOME_V283 — one glass stats card, one usage row, one compact pulse.
# ---------------------------------------------------------------------------
v283_model = read("app/src/main/java/com/marbleng/app/model/ZenHome.kt")
v283_shell = read("app/src/main/java/com/marbleng/app/ui/MarbleExpressiveShell.kt")
v283_doc = read("docs/ZEN_HOME_V283.md")
v283_test = read("app/src/test/java/com/marbleng/app/model/ZenHomeV283Test.kt")
v283_ui_test = read("app/src/test/java/com/marbleng/app/ui/ZenHomeV283UiTest.kt")

check(
    "V283 ZenHome contract, single stats card, compact graph, single usage row, and three styles",
    "object ZenHome" in v283_model
    and "const val GRAPH_HEIGHT_DP: Int = 56" in v283_model
    and "showMetrics: Boolean = true" in v282_hero
    and "ZenHome.dividerCount(" in v282_hero
    and "zen: Boolean = false" in v283_shell
    and "showMetrics = !connectInPanel" in files["homeScreen"]
    and "ZenHome.GRAPH_HEIGHT_DP.dp" in files["homeScreen"]
    and "ZenHome.usageOrder()" in files["homeScreen"]
    and "MARBLE_ZEN_HOME_V283" in v283_doc
    and "V283: `docs/ZEN_HOME_V283.md`" in files["readme"]
    and "class ZenHomeV283Test" in v283_test
    and "class ZenHomeV283UiTest" in v283_ui_test,
)

# ---------------------------------------------------------------------------
# MARBLE_ANDROID_LIVE_UPDATES_AND_UI_REPAIR_V284 — native Android live status and telemetry truth.
# ---------------------------------------------------------------------------
v284_doc = read("docs/ANDROID_LIVE_UPDATES_AND_UI_REPAIR_V284.md")
v284_test = read("app/src/test/java/com/marbleng/app/jitter/JitterWindowV238Test.kt")
v284_home_test = read("app/src/test/java/com/marbleng/app/model/HomeHeroV261Test.kt")
v284_notifier = read("app/src/main/java/com/marbleng/app/core/SmartNotifier.kt")
v284_home_model = read("app/src/main/java/com/marbleng/app/model/HomeHero.kt")
v284_active_card = files["serversScreen"].split("private fun ActiveServerCard(", 1)[1].split("/** The multi-select roster", 1)[0]
v284_testing = read("app/src/main/java/com/marbleng/app/ui/SettingsTestingPages.kt")
check(
    "V284 one selector, one Home ping and a warmed-window jitter — the surviving contract",
    # MARBLE_ANDROID_LIVE_UPDATES_AND_UI_REPAIR_V284 — the notification and the row-shape pins of
    # this pass were *replaced* by V285 (the promoted card needs a different builder, and the row
    # lost its morph altogether). What V284 established and still holds is kept here; the new
    # implementation is pinned by the V285 check below.
    'item(key = "servers-source-picker")' in files["serversScreen"]
    and "selectable = false," in files["serversScreen"]
    and 'trx("Ping controls")' not in files["serversScreen"]
    and "val deltas = entries.zipWithNext()" in files["jitterWindow"]
    and "JitterTruth.aggregate(" in files["jitterWindow"]
    and "liveJitterSamples >= MIN_LIVE_JITTER_SAMPLES" in v284_home_model
    and "livePingMs" not in v284_active_card
    and "MarbleHealthPill(" not in v284_active_card
    and "Adjust the sweep pace below" in v284_testing
    and '"${PingSpeed.percent(s.pingSpeedPercent)}%"' not in v284_testing.split('MarbleSwitchRow(', 1)[1].split('if (s.pingSpeedCustom)', 1)[0]
    and "jitter is the trimmed mean of adjacent RTT changes in the current window" in v284_test
    and "a lost sample breaks adjacency instead of bridging unrelated RTTs" in v284_test
    and "jitterUsesWarmLiveSamplesAndNeverShowsAStaleOfflineValue" in v284_home_test
    and "docs/ANDROID_LIVE_UPDATES_AND_UI_REPAIR_V284.md" in files["readme"]
    and "V284:" in files["readme"]
    and "Notification.ProgressStyle" in v284_doc
    and "سبزشدن" in read("AGENTS.md"),
)


# ---------------------------------------------------------------------------
# MARBLE_DYNAMIC_ISLAND_AND_ONE_SELECTOR_V285 — the live status reaches Android's own surface,
# the Servers page has one selector, a row has one frame, and jitter has one definition.
# ---------------------------------------------------------------------------
v285_doc = read("docs/LIVE_ISLAND_AND_ONE_SELECTOR_V285.md")
v285_live = read("app/src/main/java/com/marbleng/app/core/MarbleLiveUpdate.kt")
v285_jitter = read("app/src/main/java/com/marbleng/app/core/JitterTruth.kt")
v285_changelog = read("CHANGELOG.md")
v285_probe = read("app/src/main/java/com/marbleng/app/core/RouteProbe.kt")
v285_estimator = read("app/src/main/java/com/marbleng/app/core/LinkQualityEstimator.kt")
v285_wings = read("app/src/main/java/com/marbleng/app/ui/MarbleDockWings.kt")
v285_live_test = read("app/src/test/java/com/marbleng/app/core/MarbleLiveUpdateV285Test.kt")
v285_jitter_test = read("app/src/test/java/com/marbleng/app/core/JitterTruthV285Test.kt")
v285_ui_test = read("app/src/test/java/com/marbleng/app/ui/DynamicIslandAndOneSelectorV285Test.kt")
v285_header = files["serversScreen"].split('item(key = "servers-header")', 1)[1].split(
    "// V244 — the live route is the first answer", 1
)[0]
v285_island = v285_wings.split("internal fun MarbleConnectionIslandCapsule(", 1)[1].split(
    "MARBLE_STEADY_CONNECT_V264 — Style A's right wing", 1
)[0]
v285_promoted = v284_notifier.split("private fun liveUpdateNotification(", 1)[1].split(
    "The legacy entry point", 1
)[0]

check(
    "V285 the ongoing tunnel is a promoted Live Update with no custom view",
    # The three conditions V284's attempt missed: a promotion ask, the manifest permission, and no
    # RemoteViews in the promoted notification (a custom content view disqualifies it silently).
    ".setRequestPromotedOngoing(true)" in v285_promoted
    and ".setShortCriticalText(" in v285_promoted
    and "NotificationCompat.ProgressStyle()" in v285_promoted
    and "CATEGORY_PROGRESS" in v285_promoted
    and "MarbleLiveUpdate.isSupported(Build.VERSION.SDK_INT)" in v284_notifier
    and "setCustomContentView(" not in v285_promoted
    and "DecoratedCustomViewStyle" not in v285_promoted
    and "android.permission.POST_PROMOTED_NOTIFICATIONS" in files["manifest"]
    and "MARBLE_DYNAMIC_ISLAND_V285" in v285_live
    and "const val CHIP_MAX_CHARS: Int = 7" in v285_live
    and "const val MIN_API: Int = 36" in v285_live
    and "fun progress(status: ConnectionStatus, pingMs: Int = 0): Reading" in v285_live
    and "class MarbleLiveUpdateV285Test" in v285_live_test,
)

check(
    "V285 one source selector, one row frame and one jitter rule",
    # The header keeps Add and nothing that looks like a second source control.
    "AddServerPill(onClick = onOpenAddSheet)" in files["serversScreen"]
    and "MarbleGlyph.LAYERS" not in v285_header
    and '\"Manage sources\"' not in v285_header
    and files["serversScreen"].count('contentDescription = trx("Manage sources")') == 1
    and 'testTag("servers-source-manage")' in files["serversScreen"]
    and "onManage: () -> Unit" in files["serversScreen"]
    # One fixed corner per row, shared with the swipe reveal; a tap changes tone, not geometry.
    and "val rowShape: Shape = RoundedCornerShape(MarbleRadius.CARD.dp)" in files["serversScreen"]
    and "val contentShape = rowShape ?: RoundedCornerShape(MarbleRadius.CARD.dp)" in files["serversScreen"]
    and "modifier = Modifier.clip(rowShape)" not in files["serversScreen"]
    # The island names the phase; it no longer repeats Home's latency. The centre trigger keeps its
    # own reading (it is the connect button of a different dock style), so the pin is about the
    # capsule's own body, not the file.
    and "DockStudio.islandStateKey(state.phase)" in v285_wings
    and "state.latencyLabel" not in v285_island
    # One statistic, warmed before it speaks, in every reader.
    and "JitterTruth.aggregate(" in v285_estimator
    and "JitterTruth.estimate(" in v285_probe
    and "zipWithNext { a, b -> abs(a - b) }.average()" not in v285_probe
    and "JitterTruth.estimate(rttValues).takeIf { it >= 0 }" in v285_probe
    and "JitterTruth.estimate(times).takeIf { it >= 0 }" in v285_probe
    and "const val UNKNOWN_MS: Int = -1" in v285_jitter
    and "fun aggregate(deltas: List<Double>, minDeltas: Int = 1): Int" in v285_jitter
    and "if (clean.size >= 4) clean.dropLast(1) else clean" in v285_jitter
    and "MIN_LIVE_JITTER_SAMPLES: Int = JitterTruth.LIVE_MIN_DELTAS" in v284_home_model
    and "class JitterTruthV285Test" in v285_jitter_test
    and "class DynamicIslandAndOneSelectorV285Test" in v285_ui_test,
)

check(
    "V285 the chapter and the friendly Persian changelog record the pass",
    "## ۱. جزیرهٔ پویا: چرا قبلاً کار نمی‌کرد" in v285_doc
    and "## ۳. کادرِ دوگانهٔ ردیف‌ها" in v285_doc
    and "## ۵. قانونِ همیشگیِ یادداشتِ انتشار" in v285_doc
    and "## ۶. تست‌ها" in v285_doc
    and "LIVE_ISLAND_AND_ONE_SELECTOR_V285.md" in files["readme"]
    and "**V285:" in files["readme"]
    and "## نسخهٔ ۲۸۵" in v285_changelog
    and "حالا چه کار می‌کند؟" in v285_changelog
    and "CHANGELOG.md" in read("AGENTS.md"),
)

# ---------------------------------------------------------------------------
# MARBLE_MAGIC_CONNECT_AND_SPLIT_TUNNEL_V286 — one button for "best then connect", a jitter whose
# chain is warm, and the ONLY_SELECTED P0 that made an allow-list out of a disallow builder.
# ---------------------------------------------------------------------------
v286_doc = read("docs/MAGIC_CONNECT_AND_SPLIT_TUNNEL_V286.md")
v286_policy = read("app/src/main/java/com/marbleng/app/core/SplitTunnelPolicy.kt")
v286_service = read("app/src/main/java/com/marbleng/app/vpn/MarbleVpnService.kt")
v286_repo = files["repo"]
v286_kit = files["marbleComponents"]
v286_changelog = read("CHANGELOG.md")
v286_split_test = read("app/src/test/java/com/marbleng/app/core/JitterWindowV286Test.kt")
v286_persian_test = read("app/src/test/java/com/marbleng/app/ui/MagicConnectPersianV286Test.kt")
v286_home_model = read("app/src/main/java/com/marbleng/app/model/HomeHero.kt")

check(
    "V286 split tunnel builds one kind of list, and the chosen mode is an allow-list",
    "object SplitTunnelPolicy" in v286_policy
    and "fun plan(" in v286_policy
    and "SplitTunnelMode.ONLY_SELECTED -> if (selected.isNotEmpty())" in v286_policy
    and "val plan = SplitTunnelPolicy.plan(" in v286_service
    # The P0 itself: the mode may no longer choose the builder calls. One plan, one loop, one kind.
    and "when (settings.splitTunnelMode) {" not in v286_service
    and "if (plan.allowOnly) {" in v286_service
    and '\"split-tunnel-refused\"' in v286_service
    # A settings change that alters membership rebuilds the live tunnel.
    and "val splitTunnelChanged = previous.splitTunnelMode != v.splitTunnelMode ||" in v286_repo
    and "previous.splitTunnelPackages != v.splitTunnelPackages" in v286_repo
    and "splitTunnelChanged" in v286_repo.split("val familyChanged", 1)[1][:400]
    and "class SplitTunnelV286Test" in v286_split_test,
)

check(
    "V286 magic connect is one flow with two doors and a gate released on completion",
    "fun magicConnect(onConnect: (ProxyProfile) -> Unit): Boolean" in v286_repo
    and "var magicConnectInFlight by mutableStateOf(false)" in v286_repo
    and "fun smart(onBest: (ProxyProfile) -> Unit, onDone: () -> Unit = {})" in v286_repo
    and "postToMain { onDone() }" in v286_repo
    and "if (!accepted) postToMain { onDone() }" in v286_repo
    and "fun MarbleMagicConnectButton(" in v286_kit
    and "MarbleMagicConnectButton(" in files["homeScreen"]
    and "MarbleMagicConnectButton(" in files["serversScreen"]
    and "repo.magicConnect(onConnect)" in files["homeScreen"]
    and "repo.magicConnect(onConnect)" in files["serversScreen"]
    and "class MagicConnectV286Test" in read("app/src/test/java/com/marbleng/app/model/MagicConnectV286Test.kt"),
)

check(
    "V286 the jitter chain is warm, its count travels with the number, and the copy is Persian",
    "jitterDeltas: Int = -1" in files["models"]
    and "PingBudget.jitterSamples" in v286_repo
    and "JITTER_SAMPLE_FLOOR: Int = JitterTruth.BENCHMARK_MIN_DELTAS + 2" in files["models"]
    and "benchmarkJitterDeltas: Int = -1" in v286_home_model
    and "if (deltas >= 0) return deltas" in v286_home_model
    and '"Magic connect • wait for the running measurement to finish" to' in files["persianLexicon"]
    and "class MagicConnectPersianV286Test" in v286_persian_test
    and "trx(\"Review suggested apps\")" in files["settingsRouting"],
)

check(
    "V286 the chapter and the friendly Persian changelog record the pass",
    "## ۱. The P0: \"only these apps\" tunnelled every app" in v286_doc
    and "## ۳. Magic connect" in v286_doc
    and "## ۷. What was deliberately not done" in v286_doc
    and "MAGIC_CONNECT_AND_SPLIT_TUNNEL_V286.md" in files["readme"]
    and "**V286:" in files["readme"]
    and "## نسخهٔ ۲۸۶" in v286_changelog
    and "یک دکمه، یک تصمیم" in v286_changelog,
)

check(
    "Every merge carries a plain, friendly Persian note in the changelog",
    # MARBLE_RELEASE_NOTES_LAW_V285 — the standing rule, made mechanical. The release workflow reads
    # the changelog to build its Persian section, and the verify workflow refuses a merge that
    # changed sources without touching it.
    "CHANGELOG.md" in files["buildWorkflow"]
    and "CHANGELOG.md" in read(".github/workflows/verify.yml")
    and "## نسخهٔ" in v285_changelog
    and "این پرونده قانونِ ثابتِ این مخزن است" in v285_changelog,
)

failed = [name for name, passed in checks if not passed]

print("=== MarbleNG SYSTEM INTEGRITY ===")
for name, passed in checks:
    print(f"[{'PASS' if passed else 'FAIL'}] {name}")

print(
    f"\nchecks={len(checks)} "
    f"pass={len(checks) - len(failed)} "
    f"fail={len(failed)}"
)

if failed:
    print("\nFailed invariants:")
    for name in failed:
        print(f" - {name}")
    raise SystemExit(1)

print("Source-wide architecture invariants are internally consistent.")
