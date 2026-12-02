package com.nikeboss.messenger

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CrashScreen(colors: AppColors, errorText: String, onClearAndRestart: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().background(colors.bg).padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(32.dp))
        Text("💀", fontSize = 64.sp)
        Spacer(modifier = Modifier.height(16.dp))
        Text("Сбой в системе", color = colors.accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Box(modifier = Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(12.dp)).padding(16.dp)) {
            Column {
                Text("Что делать?", color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Text("1. Нажми «Скопировать код»\n2. Отправь его на почту:\nnikebossrecords@mail.ru\n3. Нажми «Перезапустить»", color = colors.text, fontSize = 14.sp)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(modifier = Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(12.dp)).border(1.dp, colors.dim.copy(alpha = 0.3f), RoundedCornerShape(12.dp)).padding(16.dp)) {
            Text(text = errorText.take(1000), color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Crash Log", errorText))
                copied = true
            },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.card)
        ) {
            Text(if (copied) "✓ Код скопирован!" else "Скопировать код ошибки", color = colors.text)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onClearAndRestart,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
        ) {
            Text("Перезапустить NikeBoss", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}
