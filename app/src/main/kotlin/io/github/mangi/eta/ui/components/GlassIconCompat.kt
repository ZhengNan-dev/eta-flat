package io.github.mangi.eta.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.AiScan
import top.yukonga.miuix.kmp.icon.symbol.Alarm
import top.yukonga.miuix.kmp.icon.symbol.Annotation
import top.yukonga.miuix.kmp.icon.symbol.Camera
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Compress
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.GlobalVpn
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.MemoryFunction
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Processor
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.ReplyAll
import top.yukonga.miuix.kmp.icon.symbol.RotateLeft
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.icon.symbol.SecurityCheck
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Sidebar
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.icon.symbol.Widget
import top.yukonga.miuix.kmp.symbol.toImageVector

/**
 * Miuix rc03 起移除 Glass/Basic 图标入口，图标统一迁到 Symbol 可变符号包。
 * 这里做兼容层：旧 Glass/Basic 图标名映射到 rc07 Symbol 新图标并转 ImageVector 快照，
 * 所有界面保持原用法，同时跟上 rc07 新图标效果。缺失名用最接近的 Symbol 图标强行适配：
 * Close->Close1、SettingsFill->Settings、ImageOutline->Image、FolderOutline->Folder、
 * ClockOutline->Alarm、NotesOutline->Notes、Check->Ok、SearchCleanup->SearchBoxClear。
 */
internal object GlassIconCompat {
    val Add: ImageVector by lazy { MiuixIcons.Symbol.Add.toImageVector() }
    val Ai: ImageVector by lazy { MiuixIcons.Symbol.Ai.toImageVector() }
    val AiScan: ImageVector by lazy { MiuixIcons.Symbol.AiScan.toImageVector() }
    val Annotation: ImageVector by lazy { MiuixIcons.Symbol.Annotation.toImageVector() }
    val Camera: ImageVector by lazy { MiuixIcons.Symbol.Camera.toImageVector() }
    val ChevronBackward: ImageVector by lazy { MiuixIcons.Symbol.ChevronBackward.toImageVector() }
    val ChevronForward: ImageVector by lazy { MiuixIcons.Symbol.ChevronForward.toImageVector() }
    val ClockOutline: ImageVector by lazy { MiuixIcons.Symbol.Alarm.toImageVector() }
    val Close: ImageVector by lazy { MiuixIcons.Symbol.Close.toImageVector() }
    val Compress: ImageVector by lazy { MiuixIcons.Symbol.Compress.toImageVector() }
    val Computer: ImageVector by lazy { MiuixIcons.Symbol.Computer.toImageVector() }
    val Contacts: ImageVector by lazy { MiuixIcons.Symbol.Contacts.toImageVector() }
    val Copy: ImageVector by lazy { MiuixIcons.Symbol.Copy.toImageVector() }
    val Delete: ImageVector by lazy { MiuixIcons.Symbol.Delete.toImageVector() }
    val Document: ImageVector by lazy { MiuixIcons.Symbol.Document.toImageVector() }
    val Download: ImageVector by lazy { MiuixIcons.Symbol.Download.toImageVector() }
    val Edit: ImageVector by lazy { MiuixIcons.Symbol.Edit.toImageVector() }
    val File: ImageVector by lazy { MiuixIcons.Symbol.File.toImageVector() }
    val FolderOutline: ImageVector by lazy { MiuixIcons.Symbol.Folder.toImageVector() }
    val GlobalVpn: ImageVector by lazy { MiuixIcons.Symbol.GlobalVpn.toImageVector() }
    val ImageOutline: ImageVector by lazy { MiuixIcons.Symbol.Image.toImageVector() }
    val Import: ImageVector by lazy { MiuixIcons.Symbol.Import.toImageVector() }
    val Info: ImageVector by lazy { MiuixIcons.Symbol.Info.toImageVector() }
    val Link: ImageVector by lazy { MiuixIcons.Symbol.Link.toImageVector() }
    val ListView: ImageVector by lazy { MiuixIcons.Symbol.ListView.toImageVector() }
    val MemoryFunction: ImageVector by lazy { MiuixIcons.Symbol.MemoryFunction.toImageVector() }
    val More: ImageVector by lazy { MiuixIcons.Symbol.More.toImageVector() }
    val MoreConnections: ImageVector by lazy { MiuixIcons.Symbol.MoreConnections.toImageVector() }
    val NewMessage: ImageVector by lazy { MiuixIcons.Symbol.NewMessage.toImageVector() }
    val NotesOutline: ImageVector by lazy { MiuixIcons.Symbol.Notes.toImageVector() }
    val Ok: ImageVector by lazy { MiuixIcons.Symbol.Ok.toImageVector() }
    val Pin: ImageVector by lazy { MiuixIcons.Symbol.Pin.toImageVector() }
    val Processor: ImageVector by lazy { MiuixIcons.Symbol.Processor.toImageVector() }
    val Refresh: ImageVector by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
    val Reply: ImageVector by lazy { MiuixIcons.Symbol.ReplyAll.toImageVector() }
    val RotateLeft: ImageVector by lazy { MiuixIcons.Symbol.RotateLeft.toImageVector() }
    val Search: ImageVector by lazy { MiuixIcons.Symbol.Search.toImageVector() }
    val SecurityStatus: ImageVector by lazy { MiuixIcons.Symbol.SecurityCheck.toImageVector() }
    val SettingsFill: ImageVector by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
    val Share: ImageVector by lazy { MiuixIcons.Symbol.Share.toImageVector() }
    val Sidebar: ImageVector by lazy { MiuixIcons.Symbol.Sidebar.toImageVector() }
    val Tune: ImageVector by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
    val VolumeOff: ImageVector by lazy { MiuixIcons.Symbol.VolumeOff.toImageVector() }
    val VolumeUp: ImageVector by lazy { MiuixIcons.Symbol.VolumeUp.toImageVector() }
    val Widget: ImageVector by lazy { MiuixIcons.Symbol.Widget.toImageVector() }
}

internal object BasicIconCompat {
    val Check: ImageVector by lazy { MiuixIcons.Symbol.Ok.toImageVector() }
    val SearchCleanup: ImageVector by lazy { MiuixIcons.Symbol.SearchBoxClear.toImageVector() }
}

internal val MiuixIcons.Glass: GlassIconCompat
    get() = GlassIconCompat

internal val MiuixIcons.Basic: BasicIconCompat
    get() = BasicIconCompat
