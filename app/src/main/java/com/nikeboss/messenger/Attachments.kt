package com.nikeboss.messenger

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nikeboss.messenger.network.MessageData
import com.nikeboss.messenger.network.UploadFileResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

fun MessageData.toChatMsg() = ChatMsg(
    id = id,
    text = text,
    username = username,
    nickname = nickname,
    avatar = avatar,
    avatarUrl = avatarUrl,
    replyToId = replyToId,
    msgType = msgType?.ifEmpty { "text" } ?: "text",
    fileUrl = fileUrl?.takeIf { it.isNotEmpty() },
    fileName = fileName?.takeIf { it.isNotEmpty() }
)

fun openUrl(context: Context, url: String?) {
    if (url.isNullOrEmpty()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { }
}

suspend fun uploadAttachment(context: Context, auth: String, uri: Uri): UploadFileResponse? = withContext(Dispatchers.IO) {
    try {
        val resolver = context.contentResolver
        var name = "file"
        resolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val tmp = File(context.cacheDir, "up_${System.currentTimeMillis()}")
        val input = resolver.openInputStream(uri) ?: return@withContext null
        input.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
        val part = MultipartBody.Part.createFormData("file", name, tmp.asRequestBody(mime.toMediaTypeOrNull()))
        val resp = createApi().uploadFile(auth, part).execute()
        tmp.delete()
        if (resp.isSuccessful) resp.body() else null
    } catch (e: Exception) {
        null
    }
}

@Composable
fun MsgBody(msg: ChatMsg, colors: AppColors, accent: Color) {
    val context = LocalContext.current
    Column {
        when (msg.msgType) {
            "image" -> AsyncImage(
                model = msg.fileUrl,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.width(220.dp).clip(RoundedCornerShape(12.dp)).clickable { openUrl(context, msg.fileUrl) }
            )
            "video", "file" -> Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bg.copy(alpha = 0.5f))
                    .clickable { openUrl(context, msg.fileUrl) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (msg.msgType == "video") "🎬" else "📎", fontSize = 24.sp)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        msg.fileName ?: "файл",
                        color = colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp)
                    )
                    Text(if (msg.msgType == "video") "Открыть видео" else "Скачать файл", color = accent, fontSize = 11.sp)
                }
            }
        }
        if (msg.text.isNotEmpty()) {
            if (msg.msgType != "text") Spacer(Modifier.height(6.dp))
            Text(msg.text, color = colors.text, fontSize = 15.sp)
        }
    }
}
