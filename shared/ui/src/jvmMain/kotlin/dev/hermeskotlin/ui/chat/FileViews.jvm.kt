package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import dev.hermeskotlin.ui.rememberDesktopWeb
import dev.hermeskotlin.ui.resources.*
import kotlin.io.encoding.Base64
import org.jetbrains.compose.resources.getString

/**
 * PDF parsing and drawing live in a bounded child of the bundled Java runtime. Without the runtime's launcher there's
 * no child to start, so the viewer says PDFs don't open here rather than blaming the document.
 */
@Composable
internal actual fun rememberPdfOpener(): suspend (ByteArray) -> PdfOpen = { bytes ->
    if (pdfWorkerLauncher().canExecute()) openDesktopPdf(bytes)
    else PdfOpen.Failed(getString(Res.string.desktop_pdf_unsupported))
}

/** A widget in the app's own browser, where the runtime has one; elsewhere it says it can't show. */
@Composable
internal actual fun WidgetWebView(html: String, theme: WidgetTheme, name: String, modifier: Modifier, onReport: (WidgetReport) -> Unit, onOpenLink: (String) -> Unit, onFailure: (String) -> Unit) {
    val web = rememberDesktopWeb()
    if (web == null) {
        val failure = rememberUpdatedState(onFailure)
        LaunchedEffect(Unit) { failure.value(getString(Res.string.desktop_widgets_unsupported)) }
        return
    }
    val document = remember(html, theme) { widgetDocument(html, theme, widgetFont) }
    // A link temporarily replaces the scroll report in the page title.
    val lastReport = remember(document) { mutableStateOf(WidgetReport()) }
    web.Widget(document, name, modifier, keepsWheel = { title, down ->
        val report = widgetReport(title) ?: lastReport.value
        if (down) !report.atBottom else !report.atTop
    }, onTitle = { title ->
        widgetLink(title)?.let(onOpenLink)
        widgetReport(title)?.let { report ->
            lastReport.value = report
            onReport(report)
        }
    }, onFailure = onFailure)
}

/** Geist as base64, which every widget's document embeds; read once. */
private val widgetFont: String by lazy {
    val bytes = WidgetTheme::class.java.classLoader?.getResourceAsStream("geist_regular.ttf")?.use { it.readBytes() }
    bytes?.let { Base64.encode(it) }.orEmpty()
}
