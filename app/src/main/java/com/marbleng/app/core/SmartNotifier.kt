package com.marbleng.app.core

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.marbleng.app.MainActivity
import com.marbleng.app.R
import com.marbleng.app.model.AppSettings
import com.marbleng.app.vpn.MarbleVpnService

enum class SmartNotificationKind {
    CONNECTION,
    RECOVERY,
    PRIVACY,
    NETWORK,
    SUBSCRIPTION,
    CORE,
    TEST
}

/** The five states the ongoing tunnel item can be in. One of them is always true. */
enum class ConnectionStatus {
    CONNECTING,
    PROTECTED,
    RECOVERING,
    BLOCKED,
    DISCONNECTED
}

/**
 * MARBLE_NOTIFICATION_COUNCIL_V231 — everything the ongoing notification needs to say, and
 * nothing about how it says it.
 *
 * The old API took two pre-joined strings (`"Protected • Frankfurt"`, `"42 ms • ↓ …"`), so the
 * shade had no idea which part was a state, which part was a route and which part was a
 * measurement. The service now hands over the state itself; the presentation (title, subtext,
 * chronometer, progress, actions, bidi) is decided in one place and in the user's language.
 */
data class ConnectionNotificationState(
    val status: ConnectionStatus = ConnectionStatus.CONNECTING,
    val routeName: String = "",
    /**
     * MARBLE_NOTIFICATION_SWITCH_V234 — the subscription the live route came from.
     *
     * The shade now switches both the server and the subscription in place, so it has to *show*
     * which subscription is live; without this the user would cycle sources blind.
     */
    val subscriptionName: String = "",
    val pingMs: Int = 0,
    val downBps: Long = 0L,
    val upBps: Long = 0L,
    val showTelemetry: Boolean = true,
    val showTimer: Boolean = true,
    val sessionStartedAtMs: Long = 0L,
    val iranModeLabel: String = "",
    val detail: String = "",
    /**
     * MARBLE_NOTIFICATION_PICKER_V238 — the routes the shade's picker may offer. Empty when the
     * library is empty or the item is not the live one; the RemoteViews builder draws at most
     * [NotificationRoutePicker.DEFAULT_CAP] rows from it.
     */
    val routes: List<CycleRoute> = emptyList(),
    /** The live route's id and source id — the picker marks its row from these. */
    val routeId: String = "",
    val routeSourceId: String = "",

    /**
     * MARBLE_SHADE_STUDIO_V249 — the shade's route control, as the user configured it.
     *
     * A notification that cannot be turned off is not a feature, it is a habit the product formed
     * on the user's behalf, so every part of the route control is a switch: the rows themselves,
     * the two cycling verbs, the measured ping column and the shape of the list. Defaults are what
     * V238 shipped plus the studio, so an upgrade changes nothing until someone asks for less.
     *
     * The floor ([pickerLevel]) and the page ([pickerPage]) are *not* settings: they are where the
     * user is browsing right now, held by the repository for the length of the session.
     */
    val showRoutePicker: Boolean = true,
    val showCycleVerbs: Boolean = true,
    val pickerStyle: String = ShadePickerStyle.DEFAULT.id,
    val pickerLevel: String = ShadeFloor.SERVERS.id,
    /**
     * MARBLE_SHADE_DECK_V273 — which subscription the servers floor has *opened*.
     *
     * Empty means "whatever is live". The studio had no such notion: its servers floor was
     * hard-wired to the live subscription, which is why a library of six subscriptions could only
     * ever be browsed one server deep. This is session state, like the floor and the page.
     */
    val pickerScopeSourceId: String = "",
    val pickerPage: Int = 0,
    val pickerRows: Int = NotificationRoutePicker.DEFAULT_STUDIO_ROWS,
    val showRoutePing: Boolean = true,
    /** Measured latency per route id, already formatted: an unmeasured route is simply absent. */
    val routePingLabels: Map<String, String> = emptyMap(),

    /**
     * MARBLE_SERVER_PLAN_V273 — one short plan per subscription id, for the deck's sources floor:
     * `42% · in 6 days`. A subscription whose panel never reported a plan is absent, and its row
     * prints its server count alone.
     */
    val routeSourcePlans: Map<String, String> = emptyMap()
) {
    fun signature(
        language: NotificationLanguage,
        themeId: String = NotificationTheme.DEFAULT_ID
    ): String = buildString {
        append(status.name).append('|')
        append(routeName).append('|')
        append(subscriptionName).append('|')
        if (showTelemetry) {
            append(pingMs).append('|').append(downBps).append('|').append(upBps)
        }
        append('|').append(showTimer).append('|').append(sessionStartedAtMs)
        append('|').append(iranModeLabel).append('|').append(detail)
        append('|').append(language.id)
        append('|').append(themeId)
        append('|').append(routes.map { it.id }.joinToString(",").hashCode())
        // MARBLE_SHADE_STUDIO_V249 — the control is part of what the shade shows, so a flipped
        // switch, a turned page or a newly measured ping has to re-post the item. Without these the
        // gate would swallow exactly the taps the studio exists to answer.
        append('|').append(showRoutePicker).append('|').append(showCycleVerbs)
        append('|').append(pickerStyle).append('|').append(pickerLevel)
        append('|').append(pickerScopeSourceId)
        append('|').append(pickerPage).append('|').append(pickerRows)
        append('|').append(showRoutePing)
        append('|').append(
            routePingLabels.entries
                .sortedBy { it.key }
                .joinToString(",") { "${it.key}=${it.value}" }
                .hashCode()
        )
        // MARBLE_SERVER_PLAN_V273 — a refreshed plan is a different message: a subscription that
        // crossed 90 % of its ceiling, or ran out of days, has to reach the reader without her
        // reopening the shade.
        append('|').append(
            routeSourcePlans.entries
                .sortedBy { it.key }
                .joinToString(",") { "${it.key}=${it.value}" }
                .hashCode()
        )
    }

    val ongoing: Boolean
        get() = status != ConnectionStatus.DISCONNECTED
}

class SmartNotifier(
    private val context: Context,
    private val languageSource: () -> String = { "" },
    private val themeSource: () -> NotificationTheme = { NotificationTheme.default() }
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Volatile
    private var channelsLanguage: NotificationLanguage? = null

    private val cooldowns = NotificationCooldown()
    private val ids = NotificationIdAllocator(OPTIONAL_ID_BASE, OPTIONAL_ID_RANGE)
    private val connectionGate = ConnectionSignatureGate()
    private val channelLock = Any()

    fun resolveLanguage(): NotificationLanguage {
        val locales = context.resources.configuration.locales
        val deviceLanguage = if (locales.isEmpty) "" else locales.get(0).language
        return NotificationCopy.languageFor(languageSource(), deviceLanguage)
    }

    /**
     * The four-channel table. Names and descriptions are rewritten whenever the app language
     * changes: Android keeps a user's per-channel choices, but it keeps the *first* name it was
     * given unless the app asks again, which is why a Persian app used to list English channels.
     */
    fun ensureChannels(language: NotificationLanguage = resolveLanguage()) {
        if (Build.VERSION.SDK_INT < 26) return
        if (channelsLanguage == language) return
        synchronized(channelLock) {
            if (channelsLanguage == language) return
            runCatching {
                manager.createNotificationChannelGroup(
                    NotificationChannelGroup(GROUP_ID, "MarbleNG")
                )

                val connection = NotificationChannel(
                    CHANNEL_CONNECTION,
                    NotificationCopy.channelTitle(NotificationChannelKey.CONNECTION, language),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description =
                        NotificationCopy.channelDescription(NotificationChannelKey.CONNECTION, language)
                    group = GROUP_ID
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    setLockscreenVisibility(Notification.VISIBILITY_PRIVATE)
                }

                val alerts = NotificationChannel(
                    CHANNEL_SMART,
                    NotificationCopy.channelTitle(NotificationChannelKey.ALERTS, language),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description =
                        NotificationCopy.channelDescription(NotificationChannelKey.ALERTS, language)
                    group = GROUP_ID
                    setShowBadge(true)
                    setLockscreenVisibility(Notification.VISIBILITY_PRIVATE)
                }

                // A privacy alarm is the one alert that may interrupt: it is the difference
                // between "a route died" and "traffic is being held while you believe it is not".
                val privacy = NotificationChannel(
                    CHANNEL_PRIVACY,
                    NotificationCopy.channelTitle(NotificationChannelKey.PRIVACY, language),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description =
                        NotificationCopy.channelDescription(NotificationChannelKey.PRIVACY, language)
                    group = GROUP_ID
                    setShowBadge(true)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 120L, 80L, 120L)
                    setLockscreenVisibility(Notification.VISIBILITY_PRIVATE)
                }

                val updates = NotificationChannel(
                    CHANNEL_UPDATES,
                    NotificationCopy.channelTitle(NotificationChannelKey.UPDATES, language),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description =
                        NotificationCopy.channelDescription(NotificationChannelKey.UPDATES, language)
                    group = GROUP_ID
                    setShowBadge(true)
                    setSound(null, null)
                    enableVibration(false)
                    setLockscreenVisibility(Notification.VISIBILITY_PRIVATE)
                }

                manager.createNotificationChannels(listOf(connection, alerts, privacy, updates))
                channelsLanguage = language
            }
        }
    }

    fun optionalPermissionGranted(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    // ------------------------------------------------------------------------------------------
    // the ongoing tunnel item
    // ------------------------------------------------------------------------------------------

    /**
     * The status notification: the state as the title, the route as the text, the measurement as
     * one bidi-isolated line, the session as the platform's own chronometer, and only the verbs
     * that are valid in that state.
     */
    fun connectionNotification(
        state: ConnectionNotificationState,
        language: NotificationLanguage = resolveLanguage()
    ): Notification {
        ensureChannels(language)
        val theme = themeSource()
        val title = NotificationCopy.statusTitle(state.status, language)
        val route = state.routeName.trim()
        val source = state.subscriptionName.trim()
        val routeLine = NotificationRouteCycle.routeLine(route, source)
        val detail = NotificationCopy.translate(state.detail.trim(), language)

        // MARBLE_NOTIFICATION_SWITCH_V234 — the second line of the drawn view is one slot: the
        // live `route · source`, or the reason the state is what it is ("No other server to switch
        // to", "Kill switch is holding traffic"). A detail is never appended as a third line the
        // shade has no room for.
        val secondLine = if (detail.isNotEmpty()) detail else routeLine
        val contentText = if (secondLine.isNotEmpty()) {
            secondLine
        } else {
            NotificationCopy.statusDetail(state.status, language)
        }

        val subText = if (state.iranModeLabel.isBlank()) {
            "MarbleNG"
        } else {
            "MarbleNG · ${state.iranModeLabel.take(NotificationCopy.SUB_TEXT_MAX)}"
        }

        // MARBLE_DYNAMIC_ISLAND_V285 — Android 16+ gets the platform's own live card.
        //
        // A promoted ongoing notification may not carry a custom RemoteViews layout, so the two
        // surfaces cannot be one notification: the drawn studio (below) is for every release that
        // cannot promote, and the platform card is for the ones that can. Actions are identical on
        // both, so the verbs a reader reaches for do not move between devices.
        if (state.ongoing && MarbleLiveUpdate.isSupported(Build.VERSION.SDK_INT)) {
            return liveUpdateNotification(state, language, theme, title, contentText, subText)
        }

        val routeRows = shadeRouteRows(state, language)
        val quickActions = if (state.ongoing && routeRows.isEmpty()) {
            TunnelShadeActions(
                primary = if (state.status == ConnectionStatus.BLOCKED) reconnectIntent(language) else stopServiceIntent(),
                primaryLabel = if (state.status == ConnectionStatus.BLOCKED) {
                    NotificationCopy.actionReconnect(language)
                } else {
                    NotificationCopy.actionDisconnect(language)
                },
                openApp = openAppIntent(NotificationRoute.DASHBOARD, language),
                openLabel = NotificationCopy.shadeChrome(language).openApp
            )
        } else {
            null
        }
        val shade = TunnelNotificationView.build(
            context = context,
            state = state,
            language = language,
            theme = theme,
            title = NotificationCopy.ellipsize(title, NotificationCopy.TITLE_MAX),
            routeLine = NotificationCopy.ellipsize(secondLine, NotificationCopy.TEXT_MAX),
            ping = NotificationCopy.latency(state.pingMs),
            down = "↓ ${NotificationCopy.rate(state.downBps)}",
            up = "↑ ${NotificationCopy.rate(state.upBps)}",
            picker = routeRows,
            pickerIntent = { row -> pickerIntent(row) },
            quickActions = quickActions
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(theme.accent)
            // The text fields stay: they are the accessibility stream, the fallback for every
            // surface that cannot inflate a RemoteViews layout, and what a screen reader reads.
            .setContentTitle(NotificationCopy.ellipsize(title, NotificationCopy.TITLE_MAX))
            .setContentText(NotificationCopy.ellipsize(contentText, NotificationCopy.TEXT_MAX))
            .setSubText(NotificationCopy.ellipsize(subText, NotificationCopy.SUB_TEXT_MAX))
            .setGroup(GROUP_ID)
            .setLocalOnly(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            // MARBLE_SHADE_ATELIER_V234 — one style, because `setStyle` is singular: a second
            // call (BigTextStyle, InboxStyle) silently replaces the decorator and the custom view
            // loses its header and its actions. The textual fields above are the fallback instead:
            // every surface that cannot inflate a RemoteViews layout still receives the state, the
            // route and the subscription as plain text.
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(shade.compact)
            .setCustomBigContentView(shade.expanded)
            .setContentIntent(openAppIntent(NotificationRoute.DASHBOARD, language))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(language, state.ongoing))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(state.ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setForegroundServiceBehavior(
                if (state.status == ConnectionStatus.CONNECTING) {
                    NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
                } else {
                    NotificationCompat.FOREGROUND_SERVICE_DEFERRED
                }
            )

        // MARBLE_SHADE_ATELIER_V234 — the session clock moved into the drawn view.
        //
        // It is still the platform's own `Chronometer` (it costs zero notifications and keeps
        // counting while the app is dozing), but it is now a view inside `notification_tunnel.xml`
        // instead of the timestamp in the notification header: with a decorated custom view the
        // header would draw a second clock next to the row's, and V231's own finding is that two
        // clocks in one item read as a timer. The header keeps the app name and nothing else.
        builder.setShowWhen(false)
        builder.setUsesChronometer(false)

        if (state.status == ConnectionStatus.CONNECTING || state.status == ConnectionStatus.RECOVERING) {
            builder.setProgress(0, 0, true)
        }

        if (state.ongoing) {
            // MARBLE_NOTIFICATION_SWITCH_V234 — the two route verbs act on the live tunnel instead
            // of opening a page. V231's buttons opened Servers/Subscriptions, which meant a user
            // who wanted the next node had to unlock the phone and cross a screen to do it. A
            // `PendingIntent.getService` reaches the running foreground service directly, and the
            // service re-publishes the same item with the new route, so the shade stays the place
            // the decision is made *and* the place it is applied.
            // MARBLE_SHADE_STUDIO_V249 — the two verbs are a switch too. A user who reads the
            // studio's rows and taps a name does not want two more buttons below it, and a user who
            // wants the one-tap walk does not want nine rows: the shade now offers either, both or
            // neither, and the disconnect verb stays because it is the tunnel's own off switch.
            if (state.showCycleVerbs) {
                builder.addAction(
                    R.drawable.ic_notification_switch,
                    NotificationCopy.actionNextServer(language),
                    cycleIntent(NotificationCycleKind.SERVER)
                )
                builder.addAction(
                    R.drawable.ic_notification_source,
                    NotificationCopy.actionNextSubscription(language),
                    cycleIntent(NotificationCycleKind.SUBSCRIPTION)
                )
            }
            if (state.status == ConnectionStatus.BLOCKED) {
                builder.addAction(
                    R.drawable.ic_notification_reconnect,
                    NotificationCopy.actionReconnect(language),
                    reconnectIntent(language)
                )
            } else {
                builder.addAction(
                    R.drawable.ic_notification_stop,
                    NotificationCopy.actionDisconnect(language),
                    stopServiceIntent()
                )
            }
        }

        // MARBLE_DYNAMIC_ISLAND_V285 — this is the *drawn* path, for every release that cannot
        // promote. The promotion request V284 wrapped around it is gone: a notification with a
        // RemoteViews layout is never promotable, so the two live on separate branches above.
        return builder.build()
    }

    /**
     * MARBLE_DYNAMIC_ISLAND_V285 — the ongoing tunnel as a real Android Live Update.
     *
     * Everything the platform requires is here and nothing the platform forbids is: it is ongoing,
     * it has a title, it is not colorised, it is not a group summary, it uses `ProgressStyle`, it
     * asks for promotion, and it carries **no custom content view** — the one condition V284's
     * attempt broke, which is why the request never took effect.
     *
     * The chip text and the bar come from [MarbleLiveUpdate] so the number a reader sees in the
     * status bar is the same number the model test pins.
     */
    private fun liveUpdateNotification(
        state: ConnectionNotificationState,
        language: NotificationLanguage,
        theme: NotificationTheme,
        title: String,
        contentText: String,
        subText: String
    ): Notification {
        val reading = MarbleLiveUpdate.progress(state.status, state.pingMs)
        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(reading.progress)
            .setProgressPoints(reading.points.map { point -> NotificationCompat.ProgressStyle.Point(point) })
            .setProgressSegments(
                listOf(NotificationCompat.ProgressStyle.Segment(MarbleLiveUpdate.TOTAL))
            )
        val builder = NotificationCompat.Builder(context, CHANNEL_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(theme.accent)
            .setContentTitle(NotificationCopy.ellipsize(title, NotificationCopy.TITLE_MAX))
            .setContentText(NotificationCopy.ellipsize(contentText, NotificationCopy.TEXT_MAX))
            .setSubText(NotificationCopy.ellipsize(subText, NotificationCopy.SUB_TEXT_MAX))
            .setGroup(GROUP_ID)
            .setLocalOnly(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setStyle(style)
            // The chip in the status bar — the "dynamic island" half of Live Updates.
            .setShortCriticalText(reading.chip)
            .setRequestPromotedOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent(NotificationRoute.DASHBOARD, language))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(language, state.ongoing))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setUsesChronometer(false)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        // The same two route verbs the drawn shade offers, because a reader on Android 16 must not
        // lose a control the older shade gave them.
        if (state.showCycleVerbs) {
            builder.addAction(
                R.drawable.ic_notification_switch,
                NotificationCopy.actionNextServer(language),
                cycleIntent(NotificationCycleKind.SERVER)
            )
            builder.addAction(
                R.drawable.ic_notification_source,
                NotificationCopy.actionNextSubscription(language),
                cycleIntent(NotificationCycleKind.SUBSCRIPTION)
            )
        }
        if (state.status == ConnectionStatus.BLOCKED) {
            builder.addAction(
                R.drawable.ic_notification_reconnect,
                NotificationCopy.actionReconnect(language),
                reconnectIntent(language)
            )
        } else {
            builder.addAction(
                R.drawable.ic_notification_stop,
                NotificationCopy.actionDisconnect(language),
                stopServiceIntent()
            )
        }

        return builder.build()
    }

    /**
     * The legacy entry point, kept for the paths whose text are genuinely ad hoc (a launch failure
     * before there is a state to describe). Its subtext is the platform's own second line.
     */
    fun connectionNotification(title: String, text: String, ongoing: Boolean): Notification {
        val language = resolveLanguage()
        val theme = themeSource()
        ensureChannels(language)
        return NotificationCompat.Builder(context, CHANNEL_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(theme.accent)
            .setContentTitle(NotificationCopy.ellipsize(title, NotificationCopy.TITLE_MAX))
            .setContentText(NotificationCopy.ellipsize(text, NotificationCopy.TEXT_MAX))
            .setSubText(statusSubText(text))
            .setGroup(GROUP_ID)
            .setLocalOnly(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(NotificationCopy.ellipsize(text, NotificationCopy.BIG_TEXT_MAX))
            )
            .setContentIntent(openAppIntent(NotificationRoute.DASHBOARD, language))
            .addAction(
                R.drawable.ic_notification_stop,
                NotificationCopy.actionDisconnect(language),
                stopServiceIntent()
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(language, ongoing))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /**
     * Re-post the ongoing item only when the shade would actually look different. The telemetry
     * loop ticks once a second and used to rewrite the notification every five, even when a
     * tunnel was idle: twelve identical binder calls and twelve SystemUI relayouts a minute.
     */
    fun updateConnection(
        id: Int,
        state: ConnectionNotificationState,
        language: NotificationLanguage = resolveLanguage()
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!connectionGate.allow(state.signature(language, themeSource().id), now)) return false
        val note = connectionNotification(state, language)
        return runCatching {
            manager.notify(id, note)
            true
        }.getOrDefault(false)
    }

    fun updateConnection(id: Int, title: String, text: String, ongoing: Boolean): Boolean {
        val note = connectionNotification(title, text, ongoing)
        return runCatching {
            manager.notify(id, note)
            true
        }.getOrDefault(false)
    }

    fun resetConnectionGate() {
        connectionGate.reset()
    }

    // ------------------------------------------------------------------------------------------
    // alerts
    // ------------------------------------------------------------------------------------------

    fun alert(
        kind: SmartNotificationKind,
        key: String,
        title: String,
        text: String,
        settings: AppSettings,
        minIntervalOverrideMs: Long? = null
    ): Boolean {
        if (!settings.smartNotificationsEnabled || !kindEnabled(kind, settings)) return false
        if (!optionalPermissionGranted()) return false
        val language = resolveLanguage()
        ensureChannels(language)

        val now = System.currentTimeMillis()
        val eventKey = "${kind.name}:$key"
        val cooldown = (
            minIntervalOverrideMs
                ?: settings.notificationCooldownSec.coerceIn(5, 300) * 1000L
            ).coerceAtLeast(0L)
        if (!cooldowns.allow(eventKey, now, cooldown)) return false

        val channel = channelFor(kind, settings)
        // The English label doubles as the dictionary key for the Persian one.
        val kindLabel = kindSubText(kind)
        val subText = NotificationCopy.translate(kindLabel, language)
        val localizedTitle = NotificationCopy.translate(title, language)
        val localizedText = NotificationCopy.translate(text, language)

        val priority = when (kind) {
            SmartNotificationKind.PRIVACY,
            SmartNotificationKind.RECOVERY,
            SmartNotificationKind.TEST -> NotificationCompat.PRIORITY_DEFAULT
            else -> NotificationCompat.PRIORITY_LOW
        }
        val route = routeFor(kind)

        val note = NotificationCompat.Builder(context, channel)
            .setSmallIcon(iconFor(kind))
            .setColor(toneFor(kind))
            .setContentTitle(
                NotificationCopy.ellipsize(localizedTitle, NotificationCopy.TITLE_MAX)
            )
            .setContentText(NotificationCopy.ellipsize(localizedText, NotificationCopy.TEXT_MAX))
            .setSubText(subText)
            .setGroup(GROUP_ID)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(NotificationCopy.ellipsize(localizedText, NotificationCopy.BIG_TEXT_MAX))
            )
            .setContentIntent(openAppIntent(route, language))
            .addAction(
                R.drawable.ic_notification_manage,
                NotificationCopy.actionManageAlerts(language),
                channelSettingsIntent(channel)
            )
            .setCategory(
                if (kind == SmartNotificationKind.PRIVACY) {
                    NotificationCompat.CATEGORY_ERROR
                } else {
                    NotificationCompat.CATEGORY_STATUS
                }
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(language, false))
            .setPriority(priority)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setLocalOnly(true)
            .setAutoCancel(true)
            .build()

        val id = ids.idFor(eventKey)
        return runCatching {
            manager.notify(id, note)
            postSummary(language)
            true
        }.getOrDefault(false)
    }

    /** The bundle header Android shows above two or more alerts in the same group. */
    private fun postSummary(language: NotificationLanguage) {
        val count = ids.size()
        val title = NotificationCopy.t(language, "MarbleNG alerts", "هشدارهای MarbleNG")
        val text = if (count <= 1) {
            NotificationCopy.t(language, "1 alert waiting", "۱ هشدار در انتظار")
        } else {
            NotificationCopy.t(language, "$count alerts waiting", "$count هشدار در انتظار")
        }
        val summary = NotificationCompat.Builder(context, CHANNEL_SMART)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(NotificationCopy.t(language, "Grouped", "گروه‌شده"))
            .setGroup(GROUP_ID)
            .setGroupSummary(true)
            .setLocalOnly(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(NotificationRoute.NOTIFICATIONS, language))
            .build()
        runCatching { manager.notify(SUMMARY_ID, summary) }
    }

    /**
     * The post-update notice: an update stopped the tunnel, so this is a recovery event, not a
     * status line. It used to be posted on the silent ongoing channel with no action at all.
     */
    fun restoreNotice(language: NotificationLanguage = resolveLanguage()): Boolean {
        ensureChannels(language)
        if (!optionalPermissionGranted()) return false
        val title = NotificationCopy.translate("MarbleNG was updated", language)
        val text = NotificationCopy.translate(
            "The tunnel was stopped by the update • tap to restore the last route",
            language
        )
        val note = NotificationCompat.Builder(context, CHANNEL_SMART)
            .setSmallIcon(R.drawable.ic_notification_reconnect)
            .setColor(TONE_RECOVERY)
            .setContentTitle(NotificationCopy.ellipsize(title, NotificationCopy.TITLE_MAX))
            .setContentText(NotificationCopy.ellipsize(text, NotificationCopy.TEXT_MAX))
            .setSubText(kindSubText(SmartNotificationKind.RECOVERY, language))
            .setGroup(GROUP_ID)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(NotificationCopy.ellipsize(text, NotificationCopy.BIG_TEXT_MAX))
            )
            .setContentIntent(openAppIntent(NotificationRoute.DASHBOARD, language))
            .addAction(
                R.drawable.ic_notification_reconnect,
                NotificationCopy.actionRestore(language),
                reconnectIntent(language)
            )
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .build()
        val id = ids.idFor("RESTORE:update")
        return runCatching {
            manager.notify(id, note)
            postSummary(language)
            true
        }.getOrDefault(false)
    }

    fun cancelOptional() {
        ids.activeIds().forEach { id -> runCatching { manager.cancel(id) } }
        ids.clear()
        cooldowns.clear()
        runCatching { manager.cancel(SUMMARY_ID) }
    }

    fun activeAlertCount(): Int = ids.size()

    private fun kindEnabled(kind: SmartNotificationKind, s: AppSettings): Boolean = when (kind) {
        SmartNotificationKind.CONNECTION -> s.notifyConnectionEvents
        SmartNotificationKind.RECOVERY -> s.notifyRecoveryEvents
        SmartNotificationKind.PRIVACY -> s.notifyPrivacyWarnings
        SmartNotificationKind.NETWORK -> s.notifyNetworkChanges
        SmartNotificationKind.SUBSCRIPTION -> s.notifySubscriptionEvents
        SmartNotificationKind.CORE -> s.notifyCoreUpdates
        SmartNotificationKind.TEST -> true
    }

    private fun channelFor(kind: SmartNotificationKind, s: AppSettings): String = when (kind) {
        SmartNotificationKind.PRIVACY ->
            if (s.notifyPrivacyHeadsUp) CHANNEL_PRIVACY else CHANNEL_SMART
        SmartNotificationKind.SUBSCRIPTION,
        SmartNotificationKind.CORE -> CHANNEL_UPDATES
        else -> CHANNEL_SMART
    }

    private fun iconFor(kind: SmartNotificationKind): Int = when (kind) {
        SmartNotificationKind.PRIVACY -> R.drawable.ic_notification_privacy
        SmartNotificationKind.CORE,
        SmartNotificationKind.SUBSCRIPTION -> R.drawable.ic_notification_update
        SmartNotificationKind.RECOVERY -> R.drawable.ic_notification_reconnect
        else -> R.drawable.ic_notification
    }

    private fun toneFor(kind: SmartNotificationKind): Int = when (kind) {
        SmartNotificationKind.PRIVACY -> TONE_PRIVACY
        SmartNotificationKind.RECOVERY -> TONE_RECOVERY
        SmartNotificationKind.NETWORK -> TONE_NETWORK
        SmartNotificationKind.SUBSCRIPTION,
        SmartNotificationKind.CORE -> TONE_UPDATES
        SmartNotificationKind.CONNECTION,
        SmartNotificationKind.TEST -> ACCENT
    }

    /** Where the tap lands: the page that can act on the alert, not always the first tab. */
    private fun routeFor(kind: SmartNotificationKind): NotificationRoute = when (kind) {
        SmartNotificationKind.PRIVACY,
        SmartNotificationKind.RECOVERY,
        SmartNotificationKind.NETWORK -> NotificationRoute.DIAGNOSTICS
        SmartNotificationKind.SUBSCRIPTION -> NotificationRoute.SUBSCRIPTIONS
        SmartNotificationKind.CORE -> NotificationRoute.DASHBOARD
        SmartNotificationKind.CONNECTION -> NotificationRoute.DASHBOARD
        SmartNotificationKind.TEST -> NotificationRoute.NOTIFICATIONS
    }

    // ------------------------------------------------------------------------------------------
    // intents
    // ------------------------------------------------------------------------------------------

    private fun publicVersion(language: NotificationLanguage, ongoing: Boolean): Notification =
        NotificationCompat.Builder(context, CHANNEL_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(themeSource().accent)
            .setContentTitle("MarbleNG")
            .setContentText(
                NotificationCopy.t(
                    language,
                    "Connection details hidden",
                    "جزئیات اتصال پنهان است"
                )
            )
            .setSubText(NotificationCopy.t(language, "Tunnel active", "تونل فعال است"))
            .setGroup(GROUP_ID)
            .setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .build()

    private fun openAppIntent(route: NotificationRoute, language: NotificationLanguage): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_PAGE, route.id)
            .setData(Uri.parse("marbleng://notify/${route.id}"))
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN_BASE + route.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * MARBLE_NOTIFICATION_SWITCH_V234 — the shade's own route switch.
     *
     * A distinct request code per verb, and a distinct data URI: two `PendingIntent`s that share a
     * request code are one `PendingIntent`, and `FLAG_UPDATE_CURRENT` would rewrite the first verb's
     * intent with the second's action (the exact defect V231 fixed for taps).
     */
    private fun cycleIntent(kind: NotificationCycleKind): PendingIntent {
        val action = when (kind) {
            NotificationCycleKind.SERVER -> MarbleVpnService.ACTION_CYCLE_SERVER
            NotificationCycleKind.SUBSCRIPTION -> MarbleVpnService.ACTION_CYCLE_SUBSCRIPTION
        }
        val intent = Intent(context, MarbleVpnService::class.java)
            .setAction(action)
            .setData(Uri.parse("marbleng://cycle/${kind.id}"))
            .putExtra(EXTRA_CYCLE_KIND, kind.id)
        return PendingIntent.getService(
            context,
            REQUEST_CYCLE_BASE + kind.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * MARBLE_SHADE_STUDIO_V249 — which rows the shade's route control draws.
     *
     * The decision is the user's, not the notifier's: with [ConnectionNotificationState.showRoutePicker]
     * off there are no rows at all and the item is the state plus the verbs. With it on, the style
     * picks the shape — the studio (two floors, paging, a measured ping per row) or the V238 list
     * (the live subscription's servers, then one jump row per other source) for a reader who wants
     * the shorter item. Both shapes are the same row type and the same action ids, so the rest of
     * this file does not know which one it is looking at.
     */
    private fun shadeRouteRows(
        state: ConnectionNotificationState,
        language: NotificationLanguage
    ): List<NotificationRoutePicker.PickerRow> {
        if (!state.showRoutePicker || state.routes.isEmpty()) return emptyList()
        return when (ShadePickerStyle.fromId(state.pickerStyle)) {
            ShadePickerStyle.LIST -> NotificationRoutePicker.build(
                NotificationRoutePicker.Input(
                    routes = state.routes,
                    currentId = state.routeId,
                    currentSourceId = state.routeSourceId,
                    cap = NotificationRoutePicker.DEFAULT_CAP
                )
            )
            // MARBLE_SHADE_DECK_V273 — the studio's replacement. The deck reserves room for
            // its own chrome inside one hard row budget (so SystemUI can no longer clip the row a
            // reader is paging towards), opens a subscription instead of blind-dialling its first
            // server, and makes every page reachable from one pager row.
            ShadePickerStyle.STUDIO -> ShadeDeck.view(
                routes = state.routes,
                currentId = state.routeId,
                currentSourceId = state.routeSourceId,
                state = ShadeDeckState(
                    floor = ShadeFloor.fromId(state.pickerLevel),
                    scopeSourceId = state.pickerScopeSourceId,
                    page = state.pickerPage,
                    rows = state.pickerRows,
                    showPing = state.showRoutePing
                ),
                chrome = NotificationCopy.shadeChrome(language),
                pingLabels = if (state.showRoutePing) state.routePingLabels else emptyMap(),
                sourcePlans = state.routeSourcePlans
            ).rows
        }
    }

    /**
     * MARBLE_SHADE_STUDIO_V249 — a control row's tap: turn the page, or change the floor.
     *
     * Like the V234 verbs this is a `getService` intent, so the running tunnel answers it and
     * re-publishes the item: the user stays in the shade for the whole decision. The verb travels
     * in the data URI *and* the extras, and each verb gets its own request code, so `next` can
     * never be delivered as `previous` because SystemUI reused a `PendingIntent`.
     */
    private fun shadeControlIntent(row: NotificationRoutePicker.PickerRow): PendingIntent? {
        val verb = NotificationRoutePicker.controlVerb(row.actionId)
        if (verb.isBlank()) return null
        val intent = Intent(context, MarbleVpnService::class.java)
            .setAction(MarbleVpnService.ACTION_SHADE_CONTROL)
            // MARBLE_SHADE_DECK_V273 — a deck verb can carry a payload (`source:<id>`), and a
            // subscription id is arbitrary text. It travels percent-encoded in the data URI and
            // verbatim in the extra, so `Uri.parse` can never truncate it at a slash or a space.
            .setData(Uri.parse("marbleng://shade/" + Uri.encode(verb)))
            .putExtra(MarbleVpnService.EXTRA_SHADE_CONTROL, verb)
        return PendingIntent.getService(
            context,
            REQUEST_SHADE_BASE + (verb.hashCode() and 0x0FFFFFFF),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * MARBLE_NOTIFICATION_PICKER_V238 — one picker row's tap: "make *this* route live".
     *
     * The row's identity travels in the data URI *and* the extras, so a re-delivered or
     * re-created intent always carries the exact profile it was built for. Request codes are
     * offset by the row's stable position in the picker (`actionId` hash kept positive), so two
     * rows can never share one `PendingIntent`.
     */
    private fun pickerIntent(row: NotificationRoutePicker.PickerRow): PendingIntent? = when {
        row.actionId.startsWith(NotificationRoutePicker.OPEN_APP_PREFIX) ->
            openAppIntent(NotificationRoute.DASHBOARD, resolveLanguage())
        row.actionId.startsWith(NotificationRoutePicker.CONTROL_PREFIX) -> shadeControlIntent(row)
        row.actionId.startsWith(NotificationRoutePicker.SELECT_PREFIX) -> {
            val profileId = NotificationRoutePicker.selectProfileId(row.actionId)
            if (profileId.isBlank()) {
                null
            } else {
                val intent = Intent(context, MarbleVpnService::class.java)
                    .setAction(MarbleVpnService.ACTION_SELECT_ROUTE)
                    .setData(Uri.parse("marbleng://picker/${profileId.take(48)}"))
                    .putExtra(MarbleVpnService.EXTRA_SELECT_PROFILE, profileId)
                    .putExtra(MarbleVpnService.EXTRA_SELECT_SOURCE, row.payloadSourceId)
                PendingIntent.getService(
                    context,
                    REQUEST_PICKER_BASE + (row.actionId.hashCode() and 0x0FFFFFFF),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        }
        else -> null
    }

    private fun stopServiceIntent(): PendingIntent {
        val intent = Intent(context, MarbleVpnService::class.java)
            .setAction(MarbleVpnService.ACTION_STOP)
        return PendingIntent.getService(
            context,
            REQUEST_STOP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun reconnectIntent(language: NotificationLanguage): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_RECONNECT_LAST)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_LANGUAGE, language.id)
        return PendingIntent.getActivity(
            context,
            REQUEST_RECONNECT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun channelSettingsIntent(channel: String): PendingIntent {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            REQUEST_MANAGE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACCENT = 0xFF0066CC.toInt()

        private const val TONE_PRIVACY = 0xFFB3261E.toInt()
        private const val TONE_RECOVERY = 0xFF146C2E.toInt()
        private const val TONE_NETWORK = 0xFF0B57D0.toInt()
        private const val TONE_UPDATES = 0xFF6750A4.toInt()

        // Mirrored by NotificationChannelKey; Android stores these ids on the device, so they are
        // never renamed, only added to.
        const val CHANNEL_CONNECTION = "marbleng-vpn"
        const val CHANNEL_SMART = "marbleng-smart"
        const val CHANNEL_PRIVACY = "marbleng-privacy"
        const val CHANNEL_UPDATES = "marbleng-updates"
        const val GROUP_ID = "marbleng-notifications"

        /** The page a notification tap opens; read by `MainActivity`. */
        const val EXTRA_PAGE = "marble.page"

        /** The language the notification was written in; read by `MainActivity`. */
        const val EXTRA_LANGUAGE = "marble.language"

        /** MARBLE_NOTIFICATION_SWITCH_V234 — which verb the shade's route switch carried. */
        const val EXTRA_CYCLE_KIND = "marble.cycle"

        /** "Connect the last route again", raised by the notification's own action. */
        const val ACTION_RECONNECT_LAST = "com.marbleng.RECONNECT_LAST"

        const val NOTIFICATION_ID = 7301
        private const val SUMMARY_ID = 7300
        private const val OPTIONAL_ID_BASE = 7600
        private const val OPTIONAL_ID_RANGE = 1200
        private const val REQUEST_OPEN_BASE = 7310
        private const val REQUEST_STOP = 7303
        private const val REQUEST_RECONNECT = 7304
        private const val REQUEST_MANAGE = 7305
        private const val REQUEST_CYCLE_BASE = 7312
        private const val REQUEST_PICKER_BASE = 7350

        /**
         * MARBLE_SHADE_STUDIO_V249 — the studio's own control rows. Their base sits above the
         * picker's range so a page verb and a route tap can never collide on one request code,
         * which is what would make `next page` deliver a route selection.
         */
        private const val REQUEST_SHADE_BASE = 7450

        fun formatRate(bytesPerSecond: Long): String = NotificationCopy.rate(bytesPerSecond)

        /** The channel ids the settings page lists, in reading order. */
        fun channelIds(): List<String> = NotificationChannelKey.menuOrder.map { it.id }
    }
}

/** The leading clause of a free-form status line — the legacy path's subtext. */
internal fun statusSubText(text: String): String {
    val head = text.substringBefore('•').trim().trimEnd('.', ',', ':', '-', '·').trim()
    return when {
        head.isEmpty() -> "MarbleNG"
        head.length > NotificationCopy.SUB_TEXT_MAX -> "MarbleNG"
        else -> head
    }
}

/** The English kind label; also the dictionary key for its Persian translation. */
internal fun kindSubText(kind: SmartNotificationKind): String = when (kind) {
    SmartNotificationKind.CONNECTION -> "Connection"
    SmartNotificationKind.RECOVERY -> "Recovery"
    SmartNotificationKind.PRIVACY -> "Privacy"
    SmartNotificationKind.NETWORK -> "Network"
    SmartNotificationKind.SUBSCRIPTION -> "Subscription"
    SmartNotificationKind.CORE -> "Update"
    SmartNotificationKind.TEST -> "Test"
}

internal fun kindSubText(kind: SmartNotificationKind, language: NotificationLanguage): String =
    NotificationCopy.translate(kindSubText(kind), language)
