package com.aichat.app.ui.chat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.aichat.app.data.files.FileText
import com.aichat.app.ui.common.ImageLoader
import com.aichat.app.ui.common.PdfPages
import com.aichat.app.ui.common.RemoteImage
import com.aichat.app.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 输入框工具条（提示词库 / 模板 / 联网搜索）的回调；null 表示不显示 */
data class InputTools(
    val onPrompts: (() -> Unit)? = null,
    val onTemplates: (() -> Unit)? = null,
    val templateLabel: String? = null,
    val searchOn: Boolean = false,
    val onSearch: ((Boolean) -> Unit)? = null,
)

@Composable
fun InputBar(
    text: String,
    onText: (String) -> Unit,
    images: List<String>,
    onImages: (List<String>) -> Unit,
    streaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier,
    files: List<JsonObject> = emptyList(),
    onFiles: (List<JsonObject>) -> Unit = {},
    fileSourceMax: Int = FileText.DEFAULT_FILE_MAX,
    tools: InputTools = InputTools(),
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var attachMenu by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(0) }
    // 回调里读最新值（launcher 回调在组合之外触发）
    val cur = remember { object { var images = images; var files = files } }
    cur.images = images; cur.files = files

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val urls = uris.mapNotNull { ImageLoader.uriToDataUrl(ctx, it) }
            if (urls.size < uris.size) onToast("有 ${uris.size - urls.size} 张图片读取失败")
            onImages((cur.images + urls).take(MAX_IMAGES))
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            reading += uris.size
            for (u in uris) {
                try {
                    val r = readAttachment(ctx, u, fileSourceMax)
                    if (r.images.isNotEmpty()) onImages((cur.images + r.images).take(MAX_IMAGES))
                    r.file?.let { onFiles(cur.files + it) }
                    r.notice?.let(onToast)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // 含 OutOfMemoryError / StackOverflowError（超大或畸形文件）：只提示，不崩溃
                    onToast("「${displayName(ctx, u) ?: "文件"}」读取失败：${if (e is OutOfMemoryError) "文件太大" else e.message ?: "未知错误"}")
                } finally { reading -= 1 }
            }
        }
    }

    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            // ── 附件缩略图（有才显示） ──
            if (images.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    images.forEachIndexed { i, src ->
                        Box {
                            RemoteImage(src, Modifier.size(60.dp).clip(RoundedCornerShape(com.aichat.app.ui.theme.Radii.Sm.dp)),
                                contentDescription = "待发送图片，第 ${i + 1} 张")
                            Box(
                                // 命中区 36dp（原 28dp），视觉仍是 20dp 的圆钉在右上角：
                                // 透明 Box 向左下扩出命中范围，圆的位置一个像素没动。
                                Modifier.align(Alignment.TopEnd).size(36.dp)
                                    .clickable(onClickLabel = "移除这张图片") { onImages(images.filterIndexed { j, _ -> j != i }) }
                                    .testTag("remove-image"),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.inverseSurface,
                                    shape = CircleShape,
                                    modifier = Modifier.size(20.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Close, "移除图片",
                                        tint = MaterialTheme.colorScheme.inverseOnSurface,
                                        modifier = Modifier.size(20.dp).padding(3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            FileChips(files, onRemove = { i -> onFiles(files.filterIndexed { j, _ -> j != i }) })
            if (reading > 0) {
                Text("正在读取文件…", style = MaterialTheme.typography.labelSmall, color = Palette.Fg3)
            }

            tools.templateLabel?.let { label ->
                Text("模板 · $label", style = MaterialTheme.typography.labelMedium,
                    color = Palette.AccentText, modifier = Modifier.padding(bottom = 6.dp))
            }
            val canSend = reading == 0 && (text.isNotBlank() || images.isNotEmpty() || files.isNotEmpty())
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Palette.Surface,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Row(
                    Modifier.padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Box(
                            Modifier.size(48.dp)
                                .clickable(onClickLabel = "打开输入工具") { attachMenu = true }.testTag("attach"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(Palette.Surface3),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.Add, "输入工具", Modifier.size(20.dp), tint = Palette.Fg) }
                        }
                        DropdownMenu(attachMenu, { attachMenu = false }) {
                            DropdownMenuItem(text = { Text("从相册选择") }, modifier = Modifier.testTag("attach-image"), onClick = {
                                attachMenu = false
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            DropdownMenuItem(text = { Text("选择文件（PDF / Word / PPT / Excel / 文本）") }, modifier = Modifier.testTag("attach-file"), onClick = {
                                attachMenu = false
                                docPicker.launch(arrayOf("*/*"))
                            })
                            tools.onSearch?.let { toggle ->
                                DropdownMenuItem(
                                    text = { Text(if (tools.searchOn) "关闭联网搜索" else "开启联网搜索") },
                                    modifier = Modifier.testTag("search-toggle"),
                                    onClick = { attachMenu = false; toggle(!tools.searchOn) },
                                )
                            }
                            tools.onPrompts?.let { open ->
                                DropdownMenuItem(text = { Text("插入常用语") }, modifier = Modifier.testTag("prompts-open"),
                                    onClick = { attachMenu = false; open() })
                            }
                            tools.onTemplates?.let { open ->
                                DropdownMenuItem(text = { Text("切换对话指令") }, modifier = Modifier.testTag("templates-open"),
                                    onClick = { attachMenu = false; open() })
                            }
                        }
                    }
                    Box(Modifier.weight(1f).padding(vertical = 9.dp)) {
                        if (text.isEmpty()) {
                            Text("输入消息…", style = MaterialTheme.typography.bodyMedium, color = Palette.Fg3)
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = onText,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Fg),
                            cursorBrush = SolidColor(Palette.Accent),
                            maxLines = 6,
                            // testTag('input') 必须挂在文本框本体上：performTextInput 需要
                            // RequestFocus 语义动作（容器节点没有，挂外层会让 5 个 UI 测试全挂）
                            modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp)
                                .testTag("input"),
                        )
                    }
                    if (streaming) {
                        Box(
                            Modifier.size(48.dp)
                                .clickable(onClickLabel = "停止生成", onClick = onStop).testTag("stop"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.Close, "停止", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error) }
                        }
                    } else {
                        Box(
                            Modifier.size(48.dp)
                                .clickable(enabled = canSend, onClickLabel = "发送", onClick = onSend)
                                .testTag("send"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape)
                                    .background(if (canSend) Palette.Accent else Palette.Surface3),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, "发送",
                                    tint = if (canSend) Palette.OnAccent else Palette.Disabled, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
    }
}

private const val MAX_IMAGES = 8
private const val MAX_FILE_BYTES = 40L * 1024 * 1024   // 同 app.js MAX_FILE_BYTES
private const val SCAN_PAGES = 4                        // 同 app.js renderPdfPages(min(pages, 4))

private class Attachment(val file: JsonObject?, val images: List<String>, val notice: String?)

private fun displayName(ctx: Context, u: Uri): String? = runCatching {
    ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull() ?: u.lastPathSegment

private suspend fun readAttachment(ctx: Context, u: Uri, sourceMax: Int = FileText.DEFAULT_FILE_MAX): Attachment {
    val name = displayName(ctx, u) ?: "文件"
    val mime = ctx.contentResolver.getType(u)
    if (FileText.classifyFile(name, mime) == "image") {
        val url = ImageLoader.uriToDataUrl(ctx, u) ?: throw IllegalStateException("图片读取失败")
        return Attachment(null, listOf(url), null)
    }
    val bytes = withContext(Dispatchers.IO) {
        ctx.contentResolver.openInputStream(u)!!.use { ins ->
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024); var total = 0L
            while (true) { val n = ins.read(buf); if (n < 0) break; total += n
                if (total > MAX_FILE_BYTES) throw IllegalArgumentException("文件超过 40 MB，无法读取"); out.write(buf, 0, n) }
            out.toByteArray()
        }
    }
    val ex = withContext(Dispatchers.Default) { FileText.extract(bytes, name, mime) }
    if (ex.scanned) {
        val imgs = runCatching { PdfPages.render(ctx, bytes, minOf(ex.pages ?: SCAN_PAGES, SCAN_PAGES)) }.getOrDefault(emptyList())
        val json = JsonObject(FileText.toFileJson(name, bytes.size.toLong(), ex) + ("imagePages" to JsonPrimitive(imgs.size)))
        return Attachment(json, imgs, if (imgs.isNotEmpty()) "「$name」是扫描版 PDF，已把前 ${imgs.size} 页转成图片附上，需要支持图片识别的模型"
            else "「$name」是扫描版 PDF，没有可提取的文字，请先用 OCR 转成文字版")
    }
    if (ex.text.isBlank()) throw IllegalArgumentException("没有提取到文字")
    val json = FileText.toFileJson(name, bytes.size.toLong(), ex, sourceMax)
    val trunc = (json["truncated"] as? JsonPrimitive)?.content == "true"
    return Attachment(json, emptyList(), if (trunc) "「$name」较长，只发送前 $sourceMax 字" else null)
}
