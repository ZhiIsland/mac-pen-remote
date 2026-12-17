package io.nekohasekai.screensharing.model

import io.nekohasekai.screensharing.App
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.serializer
import java.util.UUID

object AppSettings {
    var helperButton: Boolean by Persisted("helperButton", serializer(), true)
    var swipeDisplays: Boolean by Persisted("swipeDisplays", serializer(), true)
    var pressureFloor: Float by Persisted("pressureFloor", serializer(), 0f)
    var pressureCeiling: Float by Persisted("pressureCeiling", serializer(), 1f)
    var floatingKeyboard: Boolean by Persisted("floatingKeyboard", serializer(), true)
    var keyboardX: Float by Persisted("keyboardX", serializer(), 0.04f)
    var keyboardY: Float by Persisted("keyboardY", serializer(), 0.72f)
    var stashToolbar: Boolean by Persisted("stashToolbar", serializer(), false)
    var radialMenu: Boolean by Persisted("radialMenu", serializer(), true)
    var loupeScale: Float by Persisted("loupeScale", serializer(), 2.5f)
    var loupeDelay: Int by Persisted("loupeDelay", serializer(), 350)
    var pressureGain: Float by Persisted("pressureGain", serializer(), 1f)

    var penMenuActions: List<PenMenuAction> by Persisted("penMenuActions", serializer<List<PenMenuAction>>(), PenMenuAction.defaults)

    var fingerInputMode: FingerInputMode by Persisted("fingerInputMode", serializer<FingerInputMode>(), FingerInputMode.Trackpad)

    var pointerSpeed: Float by Persisted("pointerSpeed", serializer<Float>(), 1f)

    var pointerAccelerates: Boolean by Persisted("pointerAccelerates", serializer<Boolean>(), true)

    var showsMousePanel: Boolean by Persisted("showsMousePanel", serializer<Boolean>(), false)

    var mousePanelX: Float by Persisted("mousePanelX", serializer<Float>(), 1f)

    var mousePanelY: Float by Persisted("mousePanelY", serializer<Float>(), 0.8f)

    var stylusButtonScrolls: Boolean by Persisted("stylusButtonScrolls", serializer<Boolean>(), true)

    var stylusHoverScrolls: Boolean by Persisted("stylusHoverScrolls", serializer<Boolean>(), true)

    var stylusScrollSpeed: Float by Persisted("stylusScrollSpeed", serializer<Float>(), 1f)

    var stylusScrollReversed: Boolean by Persisted("stylusScrollReversed", serializer<Boolean>(), false)

    var stylusPressureScrolls: Boolean by Persisted("stylusPressureScrolls", serializer<Boolean>(), true)

    var stylusHoverAccelerates: Boolean by Persisted("stylusHoverAccelerates", serializer<Boolean>(), true)

    var stylusScrollLocksAxis: Boolean by Persisted("stylusScrollLocksAxis", serializer<Boolean>(), true)

    var stylusShowsLoupe: Boolean by Persisted("stylusShowsLoupe", serializer<Boolean>(), true)

    var stylusRejectsPalm: Boolean by Persisted("stylusRejectsPalm", serializer<Boolean>(), true)

    var stylusLongPressAction: PenShortcutAction by Persisted("stylusLongPressAction", serializer<PenShortcutAction>(), PenShortcutAction.QuickMenu)

    var stylusDoubleClickAction: PenShortcutAction by Persisted("stylusDoubleClickAction", serializer<PenShortcutAction>(), PenShortcutAction.None)

    var showsDebugInfo: Boolean by Persisted("showsDebugInfo", serializer<Boolean>(), false)

    var cursorStyle: CursorStyle by Persisted("cursorStyle", serializer<CursorStyle>(), CursorStyle.System)

    var pinchZooms: Boolean by Persisted("pinchZooms", serializer<Boolean>(), !App.instance.resources.configuration.isTablet)

    var pictureFillsScreen: Boolean by Persisted("pictureFillsScreen", serializer<Boolean>(), true)

    var followsDeviceOrientation: Boolean by Persisted("followsDeviceOrientation", serializer<Boolean>(), false)

    var floatingToolbarAnchor: FloatingToolbarAnchor by Persisted("floatingToolbarAnchor", serializer<FloatingToolbarAnchor>(), FloatingToolbarAnchor())

    var computerLayout: ComputerLayout by Persisted("computerLayout", serializer<ComputerLayout>(), ComputerLayout.Grid)

    var computerOrder: List<UUID> by Persisted("computerOrder", ListSerializer(UUIDSerializer), emptyList())

    var seenTutorials: Set<String> by Persisted("seenTutorials", serializer<Set<String>>(), emptySet())
}

@Serializable
enum class PenShortcutAction {
    None,
    QuickMenu,
    Precision,
    Keyboard,
    Toolbar,
    MissionControl,
    ShowDesktop,
    MousePanel,
    DragLock,
    FingerMode,
}

@Serializable
sealed interface CursorStyle {
    @Serializable
    @SerialName("system")
    data object System : CursorStyle

    @Serializable
    @SerialName("remote")
    data object Remote : CursorStyle

    @Serializable
    @SerialName("theme")
    data class Theme(val id: String) : CursorStyle
}

@Serializable
enum class ComputerLayout {
    @SerialName("grid")
    Grid,

    @SerialName("list")
    List,
}
