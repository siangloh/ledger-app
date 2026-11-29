package com.siangloh.ledger.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTTypeJSON
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private var activeDocumentPickerDelegate: DocumentPickerDelegate? = null

actual fun pickPlatformTextFile(onResult: (String?) -> Unit) {
    dispatch_async(dispatch_get_main_queue()) {
        try {
            val topController = findTopViewController()
            if (topController == null) {
                println("pickPlatformTextFile: no active UIViewController to present document picker")
                onResult(null)
                return@dispatch_async
            }

            // Complete any superseded picker session gracefully before replacing the delegate.
            activeDocumentPickerDelegate?.cancelSilently()

            val picker = UIDocumentPickerViewController(
                forOpeningContentTypes = listOf(UTTypeJSON, UTTypePlainText),
                asCopy = true
            )
            picker.allowsMultipleSelection = false

            val delegate = DocumentPickerDelegate(onResult)
            activeDocumentPickerDelegate = delegate
            picker.delegate = delegate

            topController.presentViewController(picker, animated = true, completion = null)
        } catch (e: Throwable) {
            println("pickPlatformTextFile failed: ${e.message}")
            activeDocumentPickerDelegate = null
            onResult(null)
        }
    }
}

private class DocumentPickerDelegate(
    private val onResult: (String?) -> Unit
) : NSObject(), UIDocumentPickerDelegateProtocol {

    private var completed = false

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>
    ) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        val text = if (url != null) readUtf8TextFromUrl(url) else null
        finish(text)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        finish(null)
    }

    fun cancelSilently() {
        finish(null)
    }

    private fun finish(text: String?) {
        if (completed) return
        completed = true
        if (activeDocumentPickerDelegate === this) {
            activeDocumentPickerDelegate = null
        }
        try {
            onResult(text)
        } catch (e: Throwable) {
            println("pickPlatformTextFile callback error: ${e.message}")
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readUtf8TextFromUrl(url: NSURL): String? {
    val accessed = url.startAccessingSecurityScopedResource()
    return try {
        NSString.stringWithContentsOfURL(
            url = url,
            encoding = NSUTF8StringEncoding,
            error = null
        )
    } catch (e: Throwable) {
        println("pickPlatformTextFile: failed to read selected file: ${e.message}")
        null
    } finally {
        if (accessed) {
            url.stopAccessingSecurityScopedResource()
        }
    }
}

private fun findTopViewController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes
        .filterIsInstance<UIWindowScene>()
    val activeScene = scenes.firstOrNull {
        it.activationState == UISceneActivationStateForegroundActive
    } ?: scenes.firstOrNull() ?: return null

    val windows = activeScene.windows.filterIsInstance<UIWindow>()
    val keyWindow = windows.firstOrNull { it.rootViewController != null } ?: return null
    var top = keyWindow.rootViewController ?: return null
    while (top.presentedViewController != null) {
        top = top.presentedViewController!!
    }
    return top
}
