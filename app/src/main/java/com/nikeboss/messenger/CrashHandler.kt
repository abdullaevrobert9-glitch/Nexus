package com.nikeboss.messenger

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class NikeBossApplication : Application() { // <--- Переименовали класс
    override fun onCreate() {
        super.onCreate()
        
        Thread.setDefaultUncaughtExceptionHandler { _, exception ->
            try {
                val stackTrace = StringWriter()
                exception.printStackTrace(PrintWriter(stackTrace))
                val errorText = "Ошибка: ${exception.message}\n\n$stackTrace"
                
                val errorFile = File(filesDir, "last_crash.txt")
                errorFile.writeText(errorText)
                
                val intent = packageManager.getLaunchIntentForPackage(packageName)
                intent?.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(intent)
                
                android.os.Process.killProcess(android.os.Process.myPid())
                System.exit(1)
            } catch (e: Exception) {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }
}
