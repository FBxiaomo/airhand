package app.airhand.android.data

import android.content.Context
import androidx.annotation.StringRes
import app.airhand.android.R
import app.airhand.android.core.OsKind
import app.airhand.android.core.optStringOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 快捷键（控制电脑时）：只存在控制端，按的是 W3C `KeyboardEvent.code`，用现有的按键协议发，被控端不用改。
 * 内置的 [id] 是它的字符串资源名，[title] 为空时显示内置的名字（跟着语言变）；自己加的 [id] 以 `custom:` 开头
 */
data class SavedShortcut(val id: String, val title: String?, val codes: List<String>) {
    /** 自己加的（只有这些能删） */
    val custom: Boolean get() = id.startsWith(CUSTOM)

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title ?: JSONObject.NULL).put("codes", JSONArray(codes))

    companion object {
        const val CUSTOM = "custom:"

        /** 一个快捷键最多几个键 */
        const val MAX_KEYS = 4

        private val MODIFIERS = setOf("ControlLeft", "ControlRight", "ShiftLeft", "ShiftRight", "AltLeft", "AltRight", "MetaLeft", "MetaRight")

        fun custom() = SavedShortcut(CUSTOM + UUID.randomUUID(), null, emptyList())

        /** Valid W3C keyboard codes exposed by the existing picker/host input mapping. */
        private val KEYS = MODIFIERS + listOf(
            "Space", "Tab", "Escape", "Enter", "Backspace", "CapsLock", "Backquote",
            "Minus", "Equal", "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight",
            "Insert", "Delete", "Home", "End", "PageUp", "PageDown", "PrintScreen",
            "BracketLeft", "BracketRight", "Backslash", "Semicolon", "Quote", "Comma",
            "Period", "Slash", "NumpadAdd", "NumpadSubtract", "NumpadMultiply",
            "NumpadDivide", "NumpadDecimal", "NumpadEnter", "ScrollLock", "Pause", "NumLock", "ContextMenu",
        ) + ('A'..'Z').map { "Key$it" } + (0..9).flatMap { listOf("Digit$it", "Numpad$it") } + (1..12).map { "F$it" }

        fun isKey(code: String): Boolean = code in KEYS

        fun validCodes(codes: List<String>): Boolean =
            codes.size in 1..MAX_KEYS && codes.distinct().size == codes.size && codes.all(::isKey)

        /** 修饰键放在前面：按顺序按下、倒序松开，先选了 C 再选 Ctrl 也是 Ctrl+C */
        fun ordered(codes: List<String>): List<String> = codes.sortedBy { if (it in MODIFIERS) 0 else 1 }

        fun parse(o: JSONObject): SavedShortcut? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val a = o.optJSONArray("codes") ?: return null
            val codes = (0 until a.length()).map { a.optString(it) }
            if (!validCodes(codes)) return null
            return SavedShortcut(id, o.optStringOrNull("title")?.takeIf { it.isNotBlank() }, ordered(codes))
        }
    }
}

data class ShortcutPreset(val id: String, @StringRes val label: Int, val codes: List<String>) {
    fun saved() = SavedShortcut(id, null, codes)
}

/** 内置的快捷键：按被控端的系统（Mac 的复制是 ⌘C，Windows / Linux 是 Ctrl+C） */
object ShortcutDefaults {
    /** 有快捷键的系统：电脑。手机那边是系统操作（通知栏、截屏……） */
    fun supports(os: OsKind): Boolean = os == OsKind.MAC || os == OsKind.WINDOWS || os == OsKind.LINUX

    fun forOs(os: OsKind): List<ShortcutPreset> = when (os) {
        OsKind.MAC -> listOf(
            ShortcutPreset("combo_cmd_tab", R.string.combo_cmd_tab, listOf("MetaLeft", "Tab")),
            ShortcutPreset("combo_spotlight", R.string.combo_spotlight, listOf("MetaLeft", "Space")),
            ShortcutPreset("combo_mission_control", R.string.combo_mission_control, listOf("ControlLeft", "ArrowUp")),
            ShortcutPreset("combo_cmd_w", R.string.combo_cmd_w, listOf("MetaLeft", "KeyW")),
            ShortcutPreset("combo_cmd_q", R.string.combo_cmd_q, listOf("MetaLeft", "KeyQ")),
            ShortcutPreset("combo_force_quit", R.string.combo_force_quit, listOf("MetaLeft", "AltLeft", "Escape")),
            ShortcutPreset("combo_lock_mac", R.string.combo_lock_mac, listOf("ControlLeft", "MetaLeft", "KeyQ")),
            ShortcutPreset("combo_screenshot_mac", R.string.combo_screenshot_mac, listOf("MetaLeft", "ShiftLeft", "Digit5")),
            ShortcutPreset("combo_copy_mac", R.string.combo_copy_mac, listOf("MetaLeft", "KeyC")),
            ShortcutPreset("combo_paste_mac", R.string.combo_paste_mac, listOf("MetaLeft", "KeyV")),
            ShortcutPreset("combo_undo_mac", R.string.combo_undo_mac, listOf("MetaLeft", "KeyZ")),
        )
        OsKind.WINDOWS -> listOf(
            ShortcutPreset("combo_ctrl_alt_del", R.string.combo_ctrl_alt_del, listOf("ControlLeft", "AltLeft", "Delete")),
            ShortcutPreset("combo_alt_tab", R.string.combo_alt_tab, listOf("AltLeft", "Tab")),
            ShortcutPreset("combo_win", R.string.combo_win, listOf("MetaLeft")),
            ShortcutPreset("combo_win_d", R.string.combo_win_d, listOf("MetaLeft", "KeyD")),
            ShortcutPreset("combo_win_e", R.string.combo_win_e, listOf("MetaLeft", "KeyE")),
            ShortcutPreset("combo_win_l", R.string.combo_win_l, listOf("MetaLeft", "KeyL")),
            ShortcutPreset("combo_alt_f4", R.string.combo_alt_f4, listOf("AltLeft", "F4")),
            ShortcutPreset("combo_task_manager", R.string.combo_task_manager, listOf("ControlLeft", "ShiftLeft", "Escape")),
            ShortcutPreset("combo_copy", R.string.combo_copy, listOf("ControlLeft", "KeyC")),
            ShortcutPreset("combo_paste", R.string.combo_paste, listOf("ControlLeft", "KeyV")),
            ShortcutPreset("combo_undo", R.string.combo_undo, listOf("ControlLeft", "KeyZ")),
            ShortcutPreset("combo_print_screen", R.string.combo_print_screen, listOf("PrintScreen")),
        )
        // 和 Windows 一样，去掉 Linux 上没有对应功能的 Win 系列和任务管理器
        OsKind.LINUX -> listOf(
            ShortcutPreset("combo_ctrl_alt_del", R.string.combo_ctrl_alt_del, listOf("ControlLeft", "AltLeft", "Delete")),
            ShortcutPreset("combo_alt_tab", R.string.combo_alt_tab, listOf("AltLeft", "Tab")),
            ShortcutPreset("combo_alt_f4", R.string.combo_alt_f4, listOf("AltLeft", "F4")),
            ShortcutPreset("combo_copy", R.string.combo_copy, listOf("ControlLeft", "KeyC")),
            ShortcutPreset("combo_paste", R.string.combo_paste, listOf("ControlLeft", "KeyV")),
            ShortcutPreset("combo_undo", R.string.combo_undo, listOf("ControlLeft", "KeyZ")),
            ShortcutPreset("combo_print_screen", R.string.combo_print_screen, listOf("PrintScreen")),
        )
        else -> emptyList()
    }

    /**
     * 保存过的列表 + 后来新加的内置快捷键：内置的删不掉，保存的列表里没有的就是新版本加的，放在最后；
     * 新版本去掉了的内置快捷键也不再显示。没保存过（[saved] 为 null）就是内置的
     */
    fun merge(os: OsKind, saved: List<SavedShortcut>?): List<SavedShortcut> {
        val presets = forOs(os)
        if (saved == null) return presets.map(ShortcutPreset::saved)
        val ids = presets.mapTo(HashSet()) { it.id }
        val kept = saved.filter { it.custom || it.id in ids }.distinctBy { it.id }
        val have = kept.mapTo(HashSet()) { it.id }
        return kept + presets.filter { it.id !in have }.map(ShortcutPreset::saved)
    }
}

/**
 * Quick-tap layouts, independent of the hold/toggle game overlay. The current System
 * profile keeps the existing shortcuts.json behaviour, including upgrades.
 */
enum class ShortcutProfile(val wire: String, @StringRes val label: Int) {
    SYSTEM("system", R.string.shortcut_profile_system),
    WORK("work", R.string.shortcut_profile_work),
    CODING("coding", R.string.shortcut_profile_coding),
    GAME("game", R.string.shortcut_profile_game);

    companion object {
        fun fromWire(wire: String): ShortcutProfile? = entries.firstOrNull { it.wire == wire }
    }
}

object ShortcutProfiles {
    fun presets(os: OsKind, profile: ShortcutProfile): List<ShortcutPreset> {
        if (!ShortcutDefaults.supports(os)) return emptyList()
        if (profile == ShortcutProfile.SYSTEM) return ShortcutDefaults.forOs(os)
        val primary = if (os == OsKind.MAC) "MetaLeft" else "ControlLeft"
        fun preset(id: String, @StringRes label: Int, vararg codes: String) =
            ShortcutPreset("profile_$id", label, codes.toList())
        fun edit(id: String, @StringRes label: Int, key: String) = preset(id, label, primary, key)
        val common = listOf(
            edit("copy", R.string.shortcut_action_copy, "KeyC"),
            edit("paste", R.string.shortcut_action_paste, "KeyV"),
            edit("cut", R.string.shortcut_action_cut, "KeyX"),
            edit("undo", R.string.shortcut_action_undo, "KeyZ"),
            if (os == OsKind.WINDOWS) edit("redo", R.string.shortcut_action_redo, "KeyY")
            else preset("redo", R.string.shortcut_action_redo, primary, "ShiftLeft", "KeyZ"),
            edit("save", R.string.shortcut_action_save, "KeyS"),
            edit("find", R.string.shortcut_action_find, "KeyF"),
            edit("select_all", R.string.shortcut_action_select_all, "KeyA"),
        )
        return when (profile) {
            ShortcutProfile.SYSTEM -> error("Handled above")
            ShortcutProfile.WORK -> common + preset(
                "switch", R.string.combo_alt_tab,
                if (os == OsKind.MAC) "MetaLeft" else "AltLeft", "Tab",
            ).let { if (os == OsKind.MAC) it.copy(label = R.string.combo_cmd_tab) else it }
            ShortcutProfile.CODING -> listOf(
                preset("palette", R.string.shortcut_action_palette, primary, "ShiftLeft", "KeyP"),
                edit("quick_open", R.string.shortcut_action_quick_open, "KeyP"),
                preset("find_files", R.string.shortcut_action_find_files, primary, "ShiftLeft", "KeyF"),
                preset("terminal", R.string.shortcut_action_terminal, "ControlLeft", "Backquote"),
                preset("comment", R.string.shortcut_action_comment, primary, "Slash"),
                preset("definition", R.string.shortcut_action_definition, "F12"),
                preset("debug", R.string.shortcut_action_debug, "F5"),
            ) + common.filter { it.id in setOf("profile_save", "profile_undo", "profile_redo") }
            // These are quick taps, not WASD hold/toggle controls; the existing
            // editable game overlay remains the appropriate place for movement.
            ShortcutProfile.GAME -> listOf(
                preset("esc", R.string.shortcut_key_escape, "Escape"),
                preset("tab", R.string.shortcut_key_tab, "Tab"),
                preset("enter", R.string.shortcut_key_enter, "Enter"),
                preset("space", R.string.shortcut_key_space, "Space"),
                preset("f1", R.string.shortcut_key_f1, "F1"),
                preset("f5", R.string.shortcut_key_f5, "F5"),
                preset("f11", R.string.shortcut_key_f11, "F11"),
                preset("screenshot", R.string.shortcut_key_print_screen, "PrintScreen"),
            )
        }
    }

    fun list(os: OsKind, profile: ShortcutProfile, saved: List<SavedShortcut>?): List<SavedShortcut> =
        if (profile == ShortcutProfile.SYSTEM) ShortcutDefaults.merge(os, saved)
        else saved ?: presets(os, profile).map(ShortcutPreset::saved)
}

/** Persist legacy system lists and versioned independent profiles atomically in the same file. */
data class ShortcutState(
    val system: Map<String, List<SavedShortcut>> = emptyMap(),
    val active: Map<String, ShortcutProfile> = emptyMap(),
    val profiles: Map<String, Map<ShortcutProfile, List<SavedShortcut>>> = emptyMap(),
) {
    fun profile(os: OsKind): ShortcutProfile = active[os.wire] ?: ShortcutProfile.SYSTEM

    fun list(os: OsKind, profile: ShortcutProfile = profile(os)): List<SavedShortcut> =
        ShortcutProfiles.list(os, profile, if (profile == ShortcutProfile.SYSTEM) system[os.wire] else profiles[os.wire]?.get(profile))

    fun select(os: OsKind, profile: ShortcutProfile): ShortcutState =
        if (!ShortcutDefaults.supports(os)) this else copy(active = active + (os.wire to profile))

    fun save(os: OsKind, profile: ShortcutProfile, items: List<SavedShortcut>): ShortcutState {
        if (!ShortcutDefaults.supports(os)) return this
        val clean = items.filter { SavedShortcut.validCodes(it.codes) }
            .distinctBy { it.id }.map { it.copy(codes = SavedShortcut.ordered(it.codes)) }
        return if (profile == ShortcutProfile.SYSTEM) copy(system = system + (os.wire to clean))
        else copy(profiles = profiles + (os.wire to (profiles[os.wire].orEmpty() + (profile to clean))))
    }

    fun reset(os: OsKind, profile: ShortcutProfile): ShortcutState =
        if (profile == ShortcutProfile.SYSTEM) copy(system = system - os.wire)
        else copy(profiles = profiles + (os.wire to (profiles[os.wire].orEmpty() - profile)))

    fun toJson(): JSONObject = JSONObject().also { o ->
        fun json(items: List<SavedShortcut>) = JSONArray(items.map(SavedShortcut::toJson))
        system.forEach { (os, items) -> o.put(os, json(items)) }
        val extras = JSONObject()
        active.forEach { (os, profile) ->
            val obj = extras.optJSONObject(os) ?: JSONObject().also { extras.put(os, it) }
            obj.put("active", profile.wire)
        }
        profiles.forEach { (os, layouts) ->
            val obj = extras.optJSONObject(os) ?: JSONObject().also { extras.put(os, it) }
            val out = JSONObject()
            layouts.forEach { (profile, items) -> out.put(profile.wire, json(items)) }
            obj.put("layouts", out)
        }
        o.put("_profiles_v1", extras)
    }

    companion object {
        fun parse(o: JSONObject): ShortcutState {
            fun items(a: JSONArray): List<SavedShortcut> =
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(SavedShortcut::parse) }.distinctBy { it.id }
            val system = mutableMapOf<String, List<SavedShortcut>>()
            val active = mutableMapOf<String, ShortcutProfile>()
            val profiles = mutableMapOf<String, Map<ShortcutProfile, List<SavedShortcut>>>()
            val extras = o.optJSONObject("_profiles_v1")
            OsKind.entries.filter(ShortcutDefaults::supports).forEach { os ->
                o.optJSONArray(os.wire)?.let { system[os.wire] = items(it) }
                val obj = extras?.optJSONObject(os.wire)
                ShortcutProfile.fromWire(obj?.optString("active").orEmpty())?.let { active[os.wire] = it }
                val stored = obj?.optJSONObject("layouts")
                if (stored != null) {
                    val layouts = mutableMapOf<ShortcutProfile, List<SavedShortcut>>()
                    ShortcutProfile.entries.filter { it != ShortcutProfile.SYSTEM }.forEach { p ->
                        stored.optJSONArray(p.wire)?.let { layouts[p] = items(it) }
                    }
                    profiles[os.wire] = layouts
                }
            }
            return ShortcutState(system, active, profiles)
        }
    }
}

/** Menu and keyboard panel share this one reactive store. Active profile is remembered per remote OS. */
class ShortcutStore(context: Context) {
    private val file = File(context.filesDir, "shortcuts.json")
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<ShortcutState> = _flow.asStateFlow()

    private fun load(): ShortcutState =
        JsonFile.read(file)?.let { runCatching { ShortcutState.parse(JSONObject(it)) }.getOrNull() } ?: ShortcutState()

    @Synchronized
    private fun update(transform: (ShortcutState) -> ShortcutState) {
        val next = transform(_flow.value)
        if (next == _flow.value) return
        JsonFile.write(file, next.toJson().toString())
        _flow.value = next
    }

    fun select(os: OsKind, profile: ShortcutProfile) = update { it.select(os, profile) }
    fun save(os: OsKind, profile: ShortcutProfile, items: List<SavedShortcut>) = update { it.save(os, profile, items) }
    fun reset(os: OsKind, profile: ShortcutProfile) = update { it.reset(os, profile) }
}
