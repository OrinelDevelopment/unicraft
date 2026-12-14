package com.orinel.unicraft.client

/** Every display source shares one rendering and interaction pipeline; kinds differ only here. */
enum class SourceKind(val native: Int, val label: String, val plural: String) {
    WINDOW(0, "Window", "Windows"), DISPLAY(1, "Display", "Displays"), VM(0, "Virtual machine", "VMs");

    val resizable get() = this == WINDOW
    val manageable get() = this == WINDOW
}

/** One row from native discovery, or a VM display resolved to its helper window. */
data class Source(
    val kind: Int, val id: Int, val pid: Int, val app: String, val title: String,
    val width: Int, val height: Int, val scale: Double = 0.0, val vm: String? = null,
    /** Display name ("DaVinci Resolve") and bundle identifier from the native side. */
    val name: String? = null, val bundle: String? = null,
) {
    /** The name people know the app by, never an executable or process name. */
    val appName get() = clean(name?.takeIf { it.isNotBlank() } ?: app.removeSuffix(".app"))
    /** Window title without a redundant app name. */
    val detail get() = clean(when (type) {
        SourceKind.WINDOW -> title.takeUnless { it.isBlank() || it == appName } ?: ""
        SourceKind.DISPLAY -> "${width}×${height}" + if (scale > 1) " @${scale.toInt()}×" else ""
        SourceKind.VM -> "${width}×${height}"
    })
    val heading get() = when (type) {
        SourceKind.WINDOW -> appName
        SourceKind.DISPLAY -> clean(title)
        SourceKind.VM -> clean(vm ?: title)
    }
    val icon get() = when (type) {
        SourceKind.WINDOW -> Icons.Key("app:" + (bundle?.takeIf { it.isNotBlank() } ?: appName), pid)
        SourceKind.DISPLAY -> Icons.DISPLAY
        SourceKind.VM -> Icons.VM
    }
    val type get() = when {
        vm != null -> SourceKind.VM
        kind == 1 -> SourceKind.DISPLAY
        else -> SourceKind.WINDOW
    }
    val label get() = clean(when (type) {
        SourceKind.VM -> "VM  /  $vm"
        SourceKind.DISPLAY -> "$title  ${width}×${height}"
        SourceKind.WINDOW -> if (detail.isBlank()) appName else "$appName  —  $detail"
    })
    /** What a layout or monitor stores to find this source again. No titles, IDs or pixels. */
    fun ref() = SourceRef(type.name, when (type) {
        SourceKind.VM -> vm!!
        SourceKind.DISPLAY -> title
        SourceKind.WINDOW -> appName
    })

    companion object {
        fun clean(text: String) = text
            .filterNot { it.isISOControl() || it == '§' || it.category == CharCategory.FORMAT }.take(160)
    }
}

/** A persisted reconnect hint: kind plus app name, display name or VM name. */
data class SourceRef(val kind: String, val key: String) {
    val type get() = runCatching { SourceKind.valueOf(kind) }.getOrDefault(SourceKind.WINDOW)
    /** Layouts from 1.x/early 2.0 stored the process name; both still match. */
    fun matches(source: Source) = source.type == type &&
        (source.ref().key == key || source.app == key || source.bundle == key)
    val label get() = "${type.label}: ${Source.clean(key).take(60)}"
    val heading get() = Source.clean(key.removeSuffix(".app")).take(60)
    val icon get() = when (type) {
        SourceKind.WINDOW -> Icons.Key("app:" + Source.clean(key.removeSuffix(".app")), 0)
        SourceKind.DISPLAY -> Icons.DISPLAY
        SourceKind.VM -> Icons.VM
    }
}
