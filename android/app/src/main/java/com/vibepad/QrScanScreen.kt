package com.vibepad

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.Size
import com.journeyapps.barcodescanner.camera.CenterCropStrategy

@Composable
internal fun QrScanScreen(onDismiss: () -> Unit, onHost: (String) -> Unit) {
    var message by remember { mutableStateOf("对准电脑端 VibePad 窗口里的二维码") }
    var headerHeight by remember { mutableStateOf<Dp?>(null) }
    val density = LocalDensity.current
    BackHandler(onBack = onDismiss)
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
    ) {
        val cameraWidth = maxWidth
        val cameraHeight = maxHeight
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("扫码连接", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = onDismiss) { Text("取消") }
            }
            Text(message, minLines = 2, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }

        val topLimit = (headerHeight ?: return@BoxWithConstraints) + 32.dp
        val side = minOf(cameraWidth - 32.dp, 320.dp, cameraHeight - topLimit - 64.dp)
        if (side <= 0.dp) return@BoxWithConstraints
        val top = (cameraHeight / 3 - side / 2).coerceAtLeast(topLimit)
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = top),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val shape = RoundedCornerShape(20.dp)
            Box(Modifier.size(side).clip(shape).border(1.dp, MaterialTheme.colorScheme.primary, shape)) {
                // Only the window is square. ZXing lays out the camera at its normal screen
                // size and maps the same central square back to the sensor for decoding.
                val sidePx = with(density) { side.roundToPx() }
                key(cameraWidth, cameraHeight, sidePx) {
                    CameraPreviewWindow(
                        modifier = Modifier.requiredSize(cameraWidth, cameraHeight),
                        sidePx = sidePx,
                        onMessage = { message = it },
                        onHost = onHost
                    )
                }
            }
            Text("手机和电脑需连接同一局域网", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CameraPreviewWindow(modifier: Modifier, sidePx: Int, onMessage: (String) -> Unit, onHost: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnHost by rememberUpdatedState(onHost)
    val currentOnMessage by rememberUpdatedState(onMessage)
    val scanner = remember(context) {
        BarcodeView(context).apply {
            setUseTextureView(true)
            previewScalingStrategy = CenterCropStrategy()
            framingRectSize = Size(sidePx, sidePx)
            decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
        }
    }

    DisposableEffect(scanner, lifecycleOwner) {
        var active = true
        var handled = false
        var lastInvalidCode: String? = null
        val cameraListener = object : CameraPreview.StateListener {
            override fun previewSized() = Unit
            override fun previewStarted() = Unit
            override fun previewStopped() = Unit
            override fun cameraClosed() = Unit
            override fun cameraError(error: Exception) {
                if (active) currentOnMessage("无法打开相机，请返回后重试，或手动填写电脑 IP")
            }
        }
        scanner.addStateListener(cameraListener)
        scanner.decodeContinuous(object : BarcodeCallback {
            override fun barcodeResult(result: BarcodeResult) {
                if (!active || handled) return
                val host = parseConnectionQr(result.text)
                if (host == null) {
                    if (lastInvalidCode != result.text) {
                        lastInvalidCode = result.text
                        currentOnMessage("二维码无效，请扫描电脑端的 VibePad 二维码")
                    }
                    return
                }
                handled = true
                scanner.pause()
                currentOnHost(host)
            }
        })
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!handled) scanner.resume()
                Lifecycle.Event.ON_PAUSE -> scanner.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            active = false
            lifecycleOwner.lifecycle.removeObserver(observer)
            scanner.stopDecoding()
            scanner.pause()
        }
    }

    AndroidView(factory = { scanner }, modifier = modifier)
}
