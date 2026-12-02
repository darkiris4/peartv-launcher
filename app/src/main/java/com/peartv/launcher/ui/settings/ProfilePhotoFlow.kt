package com.peartv.launcher.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.peartv.launcher.ui.controlcenter.Profile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val ScreenBackground = Color(0xFF101012)
private val EditorWidth = 600.dp
private val EditorHeight = 380.dp
private val ButtonColors @Composable get() = ButtonDefaults.colors(
    focusedContainerColor = Color.White,
    focusedContentColor = Color(0xFF111111),
)

/**
 * Sets the profile photo full screen. With [adjustOnly] it opens the photo
 * already sent; otherwise it shows a QR code to send one from a phone and then
 * lets the circle be placed over it. [close] leaves, saved or not.
 */
@Composable
fun ProfilePhotoFlow(adjustOnly: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    var source by remember {
        mutableStateOf(if (adjustOnly) BitmapFactory.decodeFile(Profile.sourceFile(context).path) else null)
    }
    var fresh by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(ScreenBackground), contentAlignment = Alignment.Center) {
            val photo = source
            if (photo == null) {
                WaitingForPhoto { received ->
                    fresh = true
                    source = received
                }
            } else {
                CropEditor(photo, startCentred = fresh, close = close)
            }
        }
    }
}

/** Shows the QR code and address while a phone sends a photo; [onReceived] gets the photo once it arrives. */
@Composable
private fun WaitingForPhoto(onReceived: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val address = remember { localAddress(context) }
    var url by remember { mutableStateOf<String?>(null) }
    val server = remember {
        val main = Handler(Looper.getMainLooper())
        ProfilePhotoServer { bytes ->
            val bitmap = decodeSource(bytes) ?: return@ProfilePhotoServer false
            runCatching { Profile.sourceFile(context).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
            main.post { onReceived(bitmap) }
            true
        }
    }
    DisposableEffect(server) {
        if (address != null && server.start()) url = "http://$address:${server.port}/p/${server.token}"
        onDispose { server.stop() }
    }
    val code = remember(url) { url?.let { qrCode(it) } }

    Row(horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(320.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp), contentAlignment = Alignment.Center) {
            if (code != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val module = size.width / code.size
                    code.forEachIndexed { row, line ->
                        line.forEachIndexed { column, dark ->
                            if (dark) {
                                drawRect(Color.Black, Offset(column * module, row * module), Size(module + 0.5f, module + 0.5f))
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.size(width = 460.dp, height = 320.dp), verticalArrangement = Arrangement.Center) {
            Text("Add a Photo", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(
                text = if (url == null && address == null) "This TV is not on a network, so a photo cannot be sent from a phone."
                else "Scan the code with your phone's camera, then choose a photo to send. Your phone must be on the same network as this TV.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFCCCCCC),
                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
            )
            url?.let { shown ->
                Text(shown.removePrefix("http://"), style = MaterialTheme.typography.bodySmall, color = Color(0xFF8E8E93))
            }
            Text("Back to cancel", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8E8E93), modifier = Modifier.padding(top = 24.dp))
        }
    }
}

/** Decodes a photo, shrunk so its longer side is at most [MaxSourceSide]. */
private fun decodeSource(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MaxSourceSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private const val MaxSourceSide = 2048

/** The QR code for [text] as rows of dark or light squares. */
private fun qrCode(text: String): List<List<Boolean>> {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    return List(matrix.height) { y -> List(matrix.width) { x -> matrix[x, y] } }
}

/**
 * Places a circle over the whole photo. Select on the photo picks the circle up
 * so the arrows move it; Zoom In and Zoom Out resize it; Save crops to it.
 */
@Composable
private fun CropEditor(source: Bitmap, startCentred: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val image = remember(source) { source.asImageBitmap() }
    val width = source.width.toFloat()
    val height = source.height.toFloat()
    val saved = remember { if (startCentred) Triple(0.5f, 0.5f, 1f) else Profile.savedCrop(context) }
    var across by remember { mutableFloatStateOf(saved.first) }
    var down by remember { mutableFloatStateOf(saved.second) }
    var zoom by remember { mutableFloatStateOf(saved.third) }
    var holding by remember { mutableStateOf(false) }
    val area = remember { FocusRequester() }
    val zoomIn = remember { FocusRequester() }
    BackHandler(enabled = holding) { holding = false }
    LaunchedEffect(Unit) { area.requestFocus() }

    // The circle's width in photo pixels, and its centre kept inside the photo.
    val side = min(width, height) / zoom
    val centreX = (across * width).coerceIn(side / 2f, width - side / 2f)
    val centreY = (down * height).coerceIn(side / 2f, height - side / 2f)
    fun move(dx: Float, dy: Float) {
        across = (centreX + dx * side * MoveStep) / width
        down = (centreY + dy * side * MoveStep) / height
    }

    Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            var focused by remember { mutableStateOf(false) }
            Canvas(
                Modifier
                    .size(EditorWidth, EditorHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(if (holding) 3.dp else if (focused) 2.dp else 0.dp, if (holding) Color.White else Color(0xFF8E8E93), RoundedCornerShape(14.dp))
                    .focusRequester(area)
                    .focusProperties { right = zoomIn }
                    .onFocusChanged { focused = it.isFocused; if (!it.isFocused) holding = false }
                    .onPreviewKeyEvent { event ->
                        val key = event.key
                        val isSelect = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
                        when {
                            isSelect -> {
                                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) holding = !holding
                                true
                            }
                            holding && key == Key.DirectionLeft -> { if (event.type == KeyEventType.KeyDown) move(-1f, 0f); true }
                            holding && key == Key.DirectionRight -> { if (event.type == KeyEventType.KeyDown) move(1f, 0f); true }
                            holding && key == Key.DirectionUp -> { if (event.type == KeyEventType.KeyDown) move(0f, -1f); true }
                            holding && key == Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) move(0f, 1f); true }
                            else -> false
                        }
                    }
                    .focusable(),
            ) {
                val scale = min(size.width / width, size.height / height)
                val shown = Size(width * scale, height * scale)
                val origin = Offset((size.width - shown.width) / 2f, (size.height - shown.height) / 2f)
                drawImage(image, dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()), dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()))
                val circle = Rect(
                    Offset(origin.x + (centreX - side / 2f) * scale, origin.y + (centreY - side / 2f) * scale),
                    Size(side * scale, side * scale),
                )
                // Everything outside the circle is dimmed.
                val dim = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(origin, shown))
                    addOval(circle)
                }
                drawPath(dim, Color.Black.copy(alpha = 0.6f))
                drawOval(Color.White, circle.topLeft, circle.size, style = Stroke(width = 2.dp.toPx()))
            }
            Text(
                text = if (holding) "Move the circle with the arrows. Press Select when it is on your face."
                else "Select the photo to move the circle over your face.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFCCCCCC),
                modifier = Modifier.size(width = EditorWidth, height = 44.dp),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Canvas(Modifier.size(150.dp).clip(CircleShape).background(Color.Black)) {
                drawImage(
                    image,
                    srcOffset = IntOffset((centreX - side / 2f).roundToInt(), (centreY - side / 2f).roundToInt()),
                    srcSize = IntSize(side.roundToInt(), side.roundToInt()),
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                )
            }
            Button(onClick = { zoom = min(MaxZoom, zoom * ZoomStep) }, colors = ButtonColors, modifier = Modifier.focusRequester(zoomIn)) { Text("Zoom In") }
            Button(onClick = { zoom = max(1f, zoom / ZoomStep) }, colors = ButtonColors) { Text("Zoom Out") }
            Button(
                onClick = {
                    saveCrop(context, source, centreX, centreY, side, zoom)
                    close()
                },
                colors = ButtonColors,
            ) { Text("Save") }
            Button(onClick = close, colors = ButtonColors) { Text("Cancel") }
        }
    }
}

/** Crops the circle's square out of [source] and keeps it as the profile picture. */
private fun saveCrop(context: Context, source: Bitmap, centreX: Float, centreY: Float, side: Float, zoom: Float) {
    val edge = side.roundToInt().coerceIn(1, min(source.width, source.height))
    val left = (centreX - edge / 2f).roundToInt().coerceIn(0, source.width - edge)
    val top = (centreY - edge / 2f).roundToInt().coerceIn(0, source.height - edge)
    val square = Bitmap.createBitmap(source, left, top, edge, edge)
    val picture = Bitmap.createScaledBitmap(square, Profile.PhotoSize, Profile.PhotoSize, true)
    Profile.savePhoto(context, picture, centreX / source.width, centreY / source.height, zoom)
}

/** How far one press of an arrow moves the circle, as a share of the circle's width. */
private const val MoveStep = 0.1f
private const val ZoomStep = 1.2f
private const val MaxZoom = 6f
