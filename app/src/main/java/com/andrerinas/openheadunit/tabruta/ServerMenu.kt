package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.res.Resources

/** Exact menu labels. Any unknown, duplicate or conflicting option is left untouched. */
internal class ServerLabels(private val labels: Map<ServerButton, Set<String>>) {
    fun match(value: CharSequence?): ServerButton? {
        val text = value?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return labels.entries.singleOrNull { it.value.contains(text) }?.key
    }

    companion object {
        fun installed(ctx: Context): ServerLabels {
            val res = runCatching { ctx.packageManager.getResourcesForApplication(AndroidAutoPackage.NAME) }.getOrNull()
            return fromResources(res)
        }

        @Suppress("DiscouragedApi")
        fun fromResources(res: Resources?): ServerLabels {
            fun localized(key: String) = runCatching {
                if (res == null) return@runCatching null
                val id = res.getIdentifier(key, "string", AndroidAutoPackage.NAME)
                if (id != 0) res.getString(id).trim().takeIf { it.isNotEmpty() } else null
            }.getOrNull()
            val start = "menu_action_developer_head_unit_network_server"
            return ServerLabels(mapOf(
                ServerButton.MORE to setOfNotNull(localized("abc_action_menu_overflow_description"),
                    localized("common_more_options"), "Más opciones", "More options", "Weitere Optionen"),
                ServerButton.START to setOfNotNull(localized(start), "Iniciar servidor de la unidad principal",
                    "Iniciar servidor unidad princ.", "Start head unit server", "Server für Infotainmentsystem starten"),
                ServerButton.STOP to setOfNotNull(localized(start + "_stop"), "Parar servidor unidad principal",
                    "Detener serv. unidad principal", "Detener servidor de la unidad principal",
                    "Stop head unit server", "Server für Infotainmentsystem stoppen")
            ))
        }
    }
}

internal enum class ServerButton { MORE, START, STOP }
internal enum class MenuStep { WAIT, MORE, START, STOP, RUNNING, STOPPED, ABORT }

/**
 * Works only in the settings window opened for this command. No blind toggle:
 * a restart must see Start after Stop. Each destructive transition is sent at most once.
 */
internal class ServerMenu(private val goal: ServerAction) {
    private var opened = false
    private var stopped = false
    private var started = false
    private var readyAt = 0L

    fun step(now: Long, buttons: Set<ServerButton>): MenuStep {
        if (now < readyAt) return MenuStep.WAIT
        if (started) return MenuStep.RUNNING // The real projection socket verifies startup.
        val start = ServerButton.START in buttons
        val stop = ServerButton.STOP in buttons
        if (start && stop) return MenuStep.ABORT
        if (start) {
            if (goal == ServerAction.STOP) return MenuStep.STOPPED
            started = true
            readyAt = now + 400
            return MenuStep.START
        }
        if (stop) {
            if (goal == ServerAction.START) return MenuStep.RUNNING
            if (stopped) return MenuStep.WAIT
            stopped = true
            opened = false
            readyAt = now + if (goal == ServerAction.RESTART) 1_000 else 600
            return MenuStep.STOP
        }
        if (!opened && ServerButton.MORE in buttons) {
            opened = true
            readyAt = now + 120
            return MenuStep.MORE
        }
        return MenuStep.WAIT
    }
}
