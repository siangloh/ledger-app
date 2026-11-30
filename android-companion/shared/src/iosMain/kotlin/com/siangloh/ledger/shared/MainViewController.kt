package com.siangloh.ledger.shared

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ExperimentalComposeApi
import androidx.compose.ui.platform.AccessibilitySyncOptions
import androidx.compose.ui.window.ComposeUIViewController
import com.siangloh.ledger.ui.LedgerSharedApp
import com.siangloh.ledger.ui.screens.LocalReceiptImagePicker
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

private var activeReceiptPickerDelegate: ReceiptImagePickerDelegate? = null

@OptIn(ExperimentalComposeApi::class)
fun MainViewController() = ComposeUIViewController(
    configure = {
        enforceStrictPlistSanityCheck = false
        accessibilitySyncOptions = AccessibilitySyncOptions.Always(debugLogger = null)
    }
) {
    val isSmoke = NSProcessInfo.processInfo.arguments.any { it?.toString() == "--uitest-smoke" }
    CompositionLocalProvider(LocalReceiptImagePicker provides ::pickIosReceiptImage) {
        LedgerSharedApp(runUiSmokeTest = isSmoke)
    }
}

private fun pickIosReceiptImage(onPicked: (ByteArray) -> Unit) {
    dispatch_async(dispatch_get_main_queue()) {
        try {
            if (!UIImagePickerController.isSourceTypeAvailable(
                    UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
                )
            ) {
                println("pickIosReceiptImage: photo library source type is unavailable")
                return@dispatch_async
            }

            val topController = findTopViewController()
            if (topController == null) {
                println("pickIosReceiptImage: no active UIViewController to present photo picker")
                return@dispatch_async
            }

            activeReceiptPickerDelegate?.cancelSilently()

            val picker = UIImagePickerController()
            picker.sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypePhotoLibrary
            picker.allowsEditing = false

            val delegate = ReceiptImagePickerDelegate(onPicked)
            activeReceiptPickerDelegate = delegate
            picker.delegate = delegate

            topController.presentViewController(picker, animated = true, completion = null)
        } catch (e: Throwable) {
            println("pickIosReceiptImage failed: ${e.message ?: "unknown"}")
            activeReceiptPickerDelegate = null
        }
    }
}

private class ReceiptImagePickerDelegate(
    private val onPicked: (ByteArray) -> Unit
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {

    private var completed = false

    @OptIn(ExperimentalForeignApi::class)
    override fun imagePickerController(
        picker: UIImagePickerController,
        didFinishPickingMediaWithInfo: Map<Any?, *>
    ) {
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        val bytes = image?.let { UIImageJPEGRepresentation(it, 0.85)?.toByteArray() }
        clearActiveDelegate()
        picker.dismissViewControllerAnimated(flag = true) {
            if (bytes != null && bytes.isNotEmpty()) {
                deliver(bytes)
            }
        }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        clearActiveDelegate()
        picker.dismissViewControllerAnimated(flag = true, completion = null)
    }

    fun cancelSilently() {
        completed = true
        clearActiveDelegate()
    }

    private fun clearActiveDelegate() {
        if (activeReceiptPickerDelegate === this) {
            activeReceiptPickerDelegate = null
        }
    }

    private fun deliver(bytes: ByteArray) {
        if (completed) return
        completed = true
        try {
            onPicked(bytes)
        } catch (e: Throwable) {
            println("pickIosReceiptImage callback error: ${e.message ?: "unknown"}")
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size <= 0) return ByteArray(0)
    val src = bytes ?: return ByteArray(0)
    val result = ByteArray(size)
    result.usePinned { pinned ->
        memcpy(pinned.addressOf(0), src, length)
    }
    return result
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
