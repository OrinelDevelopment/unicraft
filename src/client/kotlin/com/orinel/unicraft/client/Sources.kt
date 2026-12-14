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
) {
    val type get() = when {
        vm != null -> SourceKind.VM
        kind == 1 -> SourceKind.DISPLAY
        else -> SourceKind.WINDOW
    }
    val label get() = clean(when (type) {
        SourceKind.VM -> "VM  /  $vm"
        SourceKind.DISPLAY -> "$title  ${width}×${height}"
        SourceKind.WINDOW -> if (title.isBlank()) "$app #$id" else "$app  /  $title"
    })
    /** What a layout or monitor stores to find this source again. No titles, IDs or pixels. */
    fun ref() = SourceRef(type.name, when (type) {
        SourceKind.VM -> vm!!
        SourceKind.DISPLAY -> title
        SourceKind.WINDOW -> app
    })

    companion object {
        fun clean(text: String) = text
            .filterNot { it.isISOControl() || it == '§' || it.category == CharCategory.FORMAT }.take(160)
    }
}

/** A persisted reconnect hint: kind plus app name, display name or VM name. */
data class SourceRef(val kind: String, val key: String) {
    val type get() = runCatching { SourceKind.valueOf(kind) }.getOrDefault(SourceKind.WINDOW)
    fun matches(source: Source) = source.type == type && source.ref().key == key
    val label get() = "${type.label}: ${Source.clean(key).take(60)}"
}
