package com.vibepad

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory

@Composable
internal fun QrScanScreen(onDismiss: () -> Unit, onHost: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnHost by rememberUpdatedState(onHost)
    var message by remember { mutableStateOf("对准电脑端 VibePad 窗口里的二维码") }
    val scanner = remember(context) {
        DecoratedBarcodeView(context).apply {
            barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            viewFinder.setLaserVisibility(false)
            setStatusText("")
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
                if (active) message = "无法打开相机，请返回后重试，或手动填写电脑 IP"
            }
        }
        scanner.barcodeView.addStateListener(cameraListener)
        scanner.decodeContinuous(object : BarcodeCallback {
            override fun barcodeResult(result: BarcodeResult) {
                if (!active || handled) return
                val host = parseConnectionQr(result.text)
                if (host == null) {
                    if (lastInvalidCode != result.text) {
                        lastInvalidCode = result.text
                        message = "这不是有效的 VibePad 连接二维码，请扫描电脑端的二维码"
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
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) scanner.resume()
        onDispose {
            active = false
            lifecycleOwner.lifecycle.removeObserver(observer)
            scanner.pause()
        }
    }

    BackHandler(onBack = onDismiss)
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(80.dp) }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding().padding(16.dp)
    ) {
        // Position the actual scan frame at one third of the safe content area.
        // Short screens and longer error messages reduce the preview size so
        // the header and instructions stay clear of the system navigation bar.
        val scanCenter = maxHeight / 3
        val previewSize = minOf(maxWidth, 320.dp,
            ((scanCenter - headerHeight - 16.dp) * 2).coerceAtLeast(160.dp))
        val previewTop = (scanCenter - previewSize / 2).coerceAtLeast(headerHeight + 16.dp)
        Column(
            modifier = Modifier.fillMaxWidth().onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("扫码连接", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = onDismiss) { Text("取消") }
            }
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        Column(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = previewTop),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AndroidView(factory = { scanner }, modifier = Modifier.size(previewSize).clip(RoundedCornerShape(20.dp)))
            Text("手机和电脑需连接同一局域网", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
