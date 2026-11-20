package app.carmanager

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

val Brand = Color(0xFF1F4E79)
val Warn = Color(0xFFC62828)
val Soon = Color(0xFFEF6C00)
val Ok = Color(0xFF2E7D32)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Brand,
            secondary = Color(0xFF00796B),
            tertiary = Color(0xFFFFA000),
        ),
        content = content,
    )
}

@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "戻る") }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Brand, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                ),
            )
        },
        floatingActionButton = fab,
        content = content,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Brand, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false, singleLine: Boolean = true, placeholder: String = "") {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun DateField(label: String, value: Long?, onChange: (Long?) -> Unit, withTime: Boolean = false, clearable: Boolean = true) {
    val ctx = LocalContext.current
    fun pick() {
        val c = Calendar.getInstance().apply { timeInMillis = value ?: System.currentTimeMillis() }
        DatePickerDialog(ctx, { _, y, m, d ->
            val n = Calendar.getInstance().apply { timeInMillis = value ?: System.currentTimeMillis(); set(y, m, d) }
            if (withTime) {
                TimePickerDialog(ctx, { _, hh, mm ->
                    n.set(Calendar.HOUR_OF_DAY, hh); n.set(Calendar.MINUTE, mm); n.set(Calendar.SECOND, 0)
                    onChange(n.timeInMillis)
                }, n.get(Calendar.HOUR_OF_DAY), n.get(Calendar.MINUTE), true).show()
            } else {
                n.set(Calendar.HOUR_OF_DAY, 12); n.set(Calendar.MINUTE, 0)
                onChange(n.timeInMillis)
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { pick() }, modifier = Modifier.weight(1f)) {
            Text("$label：" + (value?.let { if (withTime) fmtDateTime(it) else fmtDate(it) } ?: "未設定"))
        }
        if (clearable && value != null) TextButton(onClick = { onChange(null) }) { Text("クリア") }
    }
}

@Composable
fun ChoiceRow(label: String, options: List<String>, value: String, onChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { o ->
                FilterChip(selected = value == o, onClick = { onChange(if (value == o) "" else o) }, label = { Text(o) })
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun Thumb(a: Attachment, sizeDp: Int = 88, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, a.path) { value = withContext(Dispatchers.IO) { Media.thumbnail(ctx, a) } }
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFDDDDDD)).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        when (a.type) {
            MediaType.VIDEO -> Icon(Icons.Default.PlayCircleFilled, "動画", tint = Color.White, modifier = Modifier.size(32.dp))
            MediaType.AUDIO -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Mic, "録音", tint = Brand); Text("録音", style = MaterialTheme.typography.labelSmall)
            }
            else -> if (b == null) Text("写真")
        }
    }
}

/** 写真・動画・録音の添付。 */
@Composable
fun AttachmentsEditor(list: List<Attachment>, onChange: (List<Attachment>) -> Unit, title: String = "写真・動画・録音") {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<File?>(null) }
    var pendingType by remember { mutableStateOf(MediaType.PHOTO) }
    val recorder = remember { AudioRecorder(ctx.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    val current by androidx.compose.runtime.rememberUpdatedState(list)

    DisposableEffect(Unit) { onDispose { recorder.stop()?.let { onChange(current + it) } } }

    val capture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) onChange(current + Attachment(f.name, pendingType)) else f?.delete()
        pending = null
    }
    val captureVideo = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) onChange(current + Attachment(f.name, MediaType.VIDEO)) else f?.delete()
        pending = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val added = uris.mapNotNull { Media.importUri(ctx, it) }
        if (added.isNotEmpty()) onChange(current + added)
    }
    fun startRec() {
        recording = recorder.start()
        if (!recording) Toast.makeText(ctx, "録音を開始できませんでした", Toast.LENGTH_SHORT).show()
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startRec() else Toast.makeText(ctx, "マイクの許可が必要です", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                val f = Media.newFile(ctx, "jpg"); pending = f; pendingType = MediaType.PHOTO
                try { capture.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
            }) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("写真") }
            OutlinedButton(onClick = {
                val f = Media.newFile(ctx, "mp4"); pending = f
                try { captureVideo.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
            }) { Icon(Icons.Default.Videocam, null); Spacer(Modifier.width(4.dp)); Text("動画") }
            if (!recording) {
                OutlinedButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRec()
                    else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                }) { Icon(Icons.Default.Mic, null); Spacer(Modifier.width(4.dp)); Text("録音") }
            } else {
                OutlinedButton(onClick = {
                    recorder.stop()?.let { onChange(current + it) }
                    recording = false
                }) { Icon(Icons.Default.Stop, null, tint = Warn); Spacer(Modifier.width(4.dp)); Text("録音停止", color = Warn) }
            }
            OutlinedButton(onClick = { pick.launch(arrayOf("image/*", "video/*", "audio/*")) }) {
                Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(4.dp)); Text("選ぶ")
            }
        }
        if (recording) Text("● 録音中…（異音が出ている間、スマホを音の近くに）", color = Warn)
        if (list.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                items(list, key = { it.path }) { a ->
                    Box {
                        Thumb(a) { Media.open(ctx, a) }
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(2.dp).size(22.dp).clip(RoundedCornerShape(11.dp))
                                .background(Color(0xAA000000)).clickable {
                                    Media.delete(ctx, a); onChange(current - a)
                                },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Default.Close, "削除", tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun InfoCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Column(Modifier.padding(12.dp)) { content() } }
}
