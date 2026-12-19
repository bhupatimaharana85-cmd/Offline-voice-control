package com.example.offlinevoice

sealed class Cmd {
    data class OpenApp(val name: String) : Cmd()
    data class Call(val target: String) : Cmd()
    data class Torch(val on: Boolean) : Cmd()
    data class Volume(val mode: String, val level: Int? = null) : Cmd()
    data class Brightness(val mode: String, val level: Int? = null) : Cmd()
    data class Panel(val which: String, val on: Boolean? = null) : Cmd()
    data class Nav(val action: String) : Cmd()
    data class Tap(val label: String) : Cmd()
    data class Scroll(val forward: Boolean) : Cmd()
    data class Timer(val seconds: Int) : Cmd()
    data class Alarm(val hour: Int, val minute: Int) : Cmd()
    data class Info(val what: String) : Cmd()
    data class Unknown(val text: String) : Cmd()
}

/** Lightweight on-device NLP: normalisation, filler removal, intent rules, slot extraction. */
object IntentParser {
    private val filler = Regex("\\b(please|hey|okay|ok|could you|can you|would you|will you|i want to|i would like to|i d like to|go ahead and|for me|the|my|a|an)\\b")
    private val verbs = Regex("\\b(open|show|turn|switch|on|off|enable|disable|go|to|settings|setting|mode|set)\\b")
    private val panels = listOf(
        "wifi" to "wifi", "bluetooth" to "bluetooth", "airplane" to "airplane", "flight mode" to "airplane",
        "mobile data" to "mobile data", "cellular" to "mobile data", "location" to "location", "gps" to "location",
        "hotspot" to "hotspot", "nfc" to "nfc", "do not disturb" to "dnd", "battery saver" to "battery",
        "display" to "display", "sound" to "sound", "storage" to "storage", "settings" to "settings"
    )

    fun normalize(raw: String): String {
        var t = raw.lowercase().replace("'", " ").replace(Regex("[^a-z0-9 ]"), " ")
        t = t.replace("wi fi", "wifi").replace("screen shot", "screenshot").replace("flash light", "flashlight")
        t = t.replace(Regex("\\b([ap]) m\\b"), "\$1m")   // "p m" -> "pm" (before 'a' is stripped as filler)
        t = filler.replace(t, " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun parse(raw: String): Cmd {
        val t = normalize(raw)
        if (t.isEmpty()) return Cmd.Unknown(raw)
        fun has(vararg k: String) = k.any { Regex("\\b$it\\b").containsMatchIn(t) }
        val nums = Numbers.all(t)
        val off = has("off", "disable")

        // ---- system navigation (Accessibility global actions)
        when {
            Regex("^((go|press|tap) )?(home|home screen)$").matches(t) -> return Cmd.Nav("home")
            Regex("^((go|press|tap) )?back$").matches(t) -> return Cmd.Nav("back")
            has("recents", "recent apps", "app switcher", "overview") -> return Cmd.Nav("recents")
            has("quick settings") -> return Cmd.Nav("quick")
            has("notifications", "notification") -> return Cmd.Nav("notifications")
            t == "lock" || (has("lock") && has("phone", "screen", "device")) -> return Cmd.Nav("lock")
            has("screenshot") -> return Cmd.Nav("screenshot")
            has("power menu", "power off", "shut down") -> return Cmd.Nav("power")
        }

        if (has("flashlight", "torch")) return Cmd.Torch(!off)

        fun adjust(): Pair<String, Int?> = when {
            has("max", "maximum", "full") -> "set" to 100
            has("min", "minimum", "lowest") -> "set" to 0
            nums.isNotEmpty() -> "set" to nums.first().coerceIn(0, 100)
            has("mute") -> "mute" to null
            has("down", "lower", "decrease", "reduce", "quieter", "dim", "dimmer", "less") -> "down" to null
            else -> "up" to null
        }
        if (has("volume", "mute", "unmute", "louder", "quieter")) { val (m, l) = adjust(); return Cmd.Volume(m, l) }
        if (has("brightness", "brighter", "dimmer", "dim")) { val (m, l) = adjust(); return Cmd.Brightness(m, l) }

        // ---- on-screen interaction
        Regex("^(tap|click|press|select)( on)? (.+)$").find(t)?.let { return Cmd.Tap(it.groupValues[3]) }
        if (has("scroll", "swipe")) return Cmd.Scroll(if (has("scroll")) has("down") else has("up"))

        // ---- timer / alarm
        if (has("timer") && nums.isNotEmpty()) {
            val mult = when { has("hour", "hours") -> 3600; has("second", "seconds") -> 1; else -> 60 }
            return Cmd.Timer((nums.first() * mult).coerceAtMost(86400))
        }
        if ((has("alarm") || t.startsWith("wake me up")) && nums.isNotEmpty()) {
            var h = nums[0]
            val m = if (nums.size >= 3 && nums[1] == 0) nums[2] else nums.getOrElse(1) { 0 }
            if (has("pm") && h < 12) h += 12
            if (has("am") && h == 12) h = 0
            if (h in 0..23 && m in 0..59) return Cmd.Alarm(h, m)
        }

        Regex("^(call|dial|phone|ring) (.+)$").find(t)?.let { return Cmd.Call(it.groupValues[2]) }

        if (has("what time", "time is it", "current time")) return Cmd.Info("time")
        if (has("date", "what day", "today")) return Cmd.Info("date")
        if (has("battery") && !has("saver")) return Cmd.Info("battery")

        // ---- settings screens ("turn on wifi", "open bluetooth settings")
        for ((k, id) in panels) {
            if (has(k) && verbs.replace(t.replace(k, " "), " ").isBlank()) {
                val state = when { off -> false; has("on", "enable", "turn", "switch") -> true; else -> null }
                return Cmd.Panel(id, state)
            }
        }

        Regex("^(open|launch|start|run|go to|switch to) (.+)$").find(t)?.let {
            return Cmd.OpenApp(it.groupValues[2].removeSuffix(" app").trim())
        }
        return Cmd.Unknown(t)
    }
}
