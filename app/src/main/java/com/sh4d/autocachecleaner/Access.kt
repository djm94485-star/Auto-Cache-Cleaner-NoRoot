package com.sh4d.autocachecleaner

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

data class Output(val code: Int, val out: String)

fun runProcess(command: List<String>, input: String = ""): Output = try {
    val p = ProcessBuilder(command).redirectErrorStream(true).start()
    val feed = thread { runCatching { p.outputStream.use { it.write(input.toByteArray()) } } }
    val out = p.inputStream.bufferedReader().readText()
    feed.join()
    Output(p.waitFor(), out)
} catch (e: Exception) {
    Output(127, e.message ?: "cannot start")
}

/** Lives in a Shizuku process with shell (adb) rights. */
class ShellService : IShell.Stub() {
    override fun destroy() { exitProcess(0) }
    override fun exec(command: Array<String>, input: String): String =
        runProcess(command.toList(), input).let { "${it.code}\n${it.out}" }
}

enum class Mode(val label: String) { ROOT("Root"), SHIZUKU("Shizuku"), NORMAL("Normal") }

object Access {
    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Asks for superuser. Blocks, so never call it on the main thread. */
    fun hasRoot() = runProcess(listOf("su", "-c", "id -u")).let { it.code == 0 && it.out.trim().endsWith("0") }

    fun shizukuRunning() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun shizukuAllowed() = shizukuRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Best available: root, then Shizuku, then normal. Blocking. */
    fun detect(): Mode = when {
        hasRoot() -> Mode.ROOT
        shizukuAllowed() -> Mode.SHIZUKU
        else -> Mode.NORMAL
    }

    @Volatile private var service: IShell? = null

    private fun shizuku(context: Context): IShell {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        val latch = CountDownLatch(1)
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(1)
        Shizuku.bindUserService(args, object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = IShell.Stub.asInterface(binder)
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) { service = null }
        })
        latch.await(15, TimeUnit.SECONDS)
        return service ?: error("Shizuku did not respond")
    }

    /** Runs a command with the rights of [mode]. Call from a worker thread. */
    fun run(context: Context, mode: Mode, command: List<String>, input: String = ""): Output = when (mode) {
        Mode.ROOT -> {
            val line = command.joinToString(" ") { q(it) }
            // nsenter: use the global mount namespace so other apps' data is visible
            runProcess(listOf("su", "-c", "if command -v nsenter >/dev/null; then exec nsenter -t 1 -m $line; else exec $line; fi"), input)
        }
        Mode.SHIZUKU -> {
            val reply = shizuku(context).exec(command.toTypedArray(), input)
            Output(reply.substringBefore('\n').toIntOrNull() ?: 1, reply.substringAfter('\n'))
        }
        Mode.NORMAL -> runProcess(command, input)
    }
}
