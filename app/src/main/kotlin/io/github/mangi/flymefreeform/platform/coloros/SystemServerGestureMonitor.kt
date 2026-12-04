package io.github.mangi.flymefreeform.platform.coloros

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.input.InputManager
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Display
import android.view.InputChannel
import android.view.InputEvent
import android.view.InputEventReceiver
import android.view.MotionEvent
import java.lang.reflect.Method

/**
 * @author bomo system_server 进程内的角落 gesture monitor。
 *
 * 为什么必须建在本进程：`pilferPointers()` 抢下的只是「这一条 monitor 通道」的投递权，事件仍然
 * 落在本进程。monitor 若建在 SystemUI，抢完之后 MOVE 全进 SystemUI，system_server 里的
 * [ColorOsFreeformCoordinator] 只收到 DOWN，引擎停在 Armed，扇形表现为「间歇性呼不出」。
 * 这也是 ColorOS 17 上不再用 SystemUI SPY 窗口（type=2024）的关键原因：那个窗口还会盖住
 * 应用底部按钮，且在 17 上收不到事件。
 *
 * 硬性约束：
 * 1. 每个事件都必须 `finishInputEvent`，否则通道被判 not responsive 后不再投递；
 * 2. 建立失败必须把系统侧通道 dispose 掉，绝不留一条没人读的活通道；
 * 3. 任何异常都不得抛到 system_server 的输入线程之外；
 * 4. 抢流只在协调器判定引擎 Activate 之后发生（DOWN 就抢会把普通点击一并吞掉）。
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
internal class SystemServerGestureMonitor(
    context: Context,
    private val onEvent: (MotionEvent) -> Unit,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val inputManager: InputManager? =
        runCatching { context.getSystemService(InputManager::class.java) }.getOrNull()

    private val monitorGestureInput: Method? =
        runCatching {
            InputManager::class.java
                .getMethod("monitorGestureInput", String::class.java, Integer.TYPE)
                .apply { isAccessible = true }
        }.getOrNull()

    private val getInputChannel: Method? =
        runCatching { INPUT_MONITOR_CLASS.getMethod("getInputChannel").apply { isAccessible = true } }.getOrNull()

    private val pilferPointers: Method? =
        runCatching { INPUT_MONITOR_CLASS.getMethod("pilferPointers").apply { isAccessible = true } }.getOrNull()

    private var thread: HandlerThread? = null
    private var monitor: Any? = null
    private var receiver: InputEventReceiver? = null

    @Volatile
    private var pilfered = false

    /** 建 monitor；返回 false 表示没建起来，调用方自行回退。 */
    fun start(name: String): Boolean {
        if (receiver != null) return true
        val manager = inputManager ?: return fail("MONITOR_INPUT_MANAGER_MISSING")
        val monitorMethod = monitorGestureInput ?: return fail("MONITOR_API_MISSING")
        val channelMethod = getInputChannel ?: return fail("MONITOR_CHANNEL_API_MISSING")
        if (pilferPointers == null) return fail("MONITOR_PILFER_API_MISSING")

        var worker: HandlerThread? = null
        return try {
            val started = HandlerThread(THREAD_NAME, Process.THREAD_PRIORITY_DISPLAY).apply { start() }
            worker = started
            val created = monitorMethod.invoke(manager, name, Display.DEFAULT_DISPLAY)
            val rawChannel = channelMethod.invoke(created)
            val channel = rawChannel as? InputChannel
            if (channel == null) {
                releaseQuietly(rawChannel)
                started.quitSafely()
                fail("MONITOR_CHANNEL_MISSING")
            } else {
                val createdReceiver =
                    object : InputEventReceiver(channel, started.looper) {
                        private var lastEventTime = Long.MIN_VALUE
                        private var lastAction = -1
                        private var lastX = Float.NaN
                        private var lastY = Float.NaN

                        override fun onInputEvent(event: InputEvent) {
                            deliver(event)
                        }

                        // Android 14 起框架先调双参版本；本类覆写它可避免被基类内部转调链绕开。
                        override fun onInputEvent(event: InputEvent, displayId: Int) {
                            deliver(event)
                        }

                        private fun deliver(event: InputEvent) {
                            val motion = event as? MotionEvent
                            if (motion == null) {
                                finishQuietly(event, false)
                                return
                            }
                            // ColorOS 17 实测：同一个 InputEvent 会经两条回调各来一次（相隔 1~9ms），
                            // 不去重会让引擎收到重复 DOWN（重新 reset）与重复 UP，诊断计数也会翻倍。
                            if (isRepeated(motion)) {
                                finishQuietly(event, pilfered)
                                return
                            }
                            remember(motion)
                            var handled = false
                            try {
                                // 诊断：只记首尾，量极小；用于区分「通道没收到」与「引擎没判定」。
                                when (motion.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> logger(Log.INFO, "MONITOR_DOWN", null)
                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                        logger(Log.INFO, "MONITOR_UP", null)
                                    else -> Unit
                                }
                                try {
                                    onEvent(motion)
                                } catch (error: RuntimeException) {
                                    logger(Log.WARN, "MONITOR_EVENT_DISPATCH_FAILED", error)
                                }
                                handled = pilfered
                            } finally {
                                finishQuietly(event, handled)
                            }
                        }

                        private fun finishQuietly(event: InputEvent, handled: Boolean) {
                            try {
                                finishInputEvent(event, handled)
                            } catch (_: IllegalArgumentException) {
                                // 通道已释放，无需再 finish。
                            } catch (_: IllegalStateException) {
                                // 同一事件被 finish 过两次（重复投递已被拦截时的残留）。
                            }
                        }

                        private fun isRepeated(motion: MotionEvent): Boolean =
                            motion.eventTime == lastEventTime &&
                                motion.actionMasked == lastAction &&
                                motion.x == lastX &&
                                motion.y == lastY

                        private fun remember(motion: MotionEvent) {
                            lastEventTime = motion.eventTime
                            lastAction = motion.actionMasked
                            lastX = motion.x
                            lastY = motion.y
                        }
                    }
                thread = worker
                monitor = created
                receiver = createdReceiver
                pilfered = false
                logger(Log.INFO, "MONITOR_READY_$name", null)
                true
            }
        } catch (error: Throwable) {
            runCatching { worker?.quitSafely() }
            thread = null
            monitor = null
            receiver = null
            logger(Log.WARN, "MONITOR_START_FAILED", error)
            false
        }
    }

    /**
     * 抢下这条流：调用后应用侧会收到 ACTION_CANCEL，后续事件只投给我们。
     * 可重复调用（每次手势开始只需一次），抬指时由 [stopPilfer] 复位。
     */
    fun pilfer(): Boolean {
        if (pilfered) return true
        val instance = monitor ?: return false
        val method = pilferPointers ?: return false
        return try {
            method.invoke(instance)
            pilfered = true
            true
        } catch (error: ReflectiveOperationException) {
            logger(Log.WARN, "MONITOR_PILFER_FAILED", error)
            false
        } catch (error: RuntimeException) {
            logger(Log.WARN, "MONITOR_PILFER_FAILED", error)
            false
        }
    }

    /** 一段手势结束（UP/CANCEL）后复位，下一段手势重新按需抢流。 */
    fun stopPilfer() {
        pilfered = false
    }

    fun stop() {
        val current = receiver
        val currentMonitor = monitor
        receiver = null
        monitor = null
        pilfered = false
        if (current != null) {
            runCatching { current.javaClass.getMethod("dispose").invoke(current) }
        }
        // 停读不等于注销：dispatcher 里仍登记着这条通道，光是没人读就会让下一次触摸等满 5s
        // 被判 not responsive，整机弹出「进程 system 没有响应」。必须把系统侧通道一起释放。
        if (currentMonitor != null) releaseMonitor(currentMonitor)
        val worker = thread
        thread = null
        runCatching { worker?.quitSafely() }
    }

    /** 释放 [monitor] 持有的系统侧通道：优先 `dispose()`，否则取 `mInputChannel` 直接 dispose。 */
    private fun releaseMonitor(instance: Any) {
        val disposed =
            runCatching { instance.javaClass.getMethod("dispose").invoke(instance) }.isSuccess
        if (disposed) {
            logger(Log.INFO, "MONITOR_RELEASED_dispose", null)
            return
        }
        val channel =
            runCatching {
                instance.javaClass
                    .getDeclaredField("mInputChannel")
                    .apply { isAccessible = true }
                    .get(instance)
            }.getOrNull()
        releaseQuietly(channel)
        logger(Log.INFO, "MONITOR_RELEASED_channel", null)
    }

    private fun releaseQuietly(channel: Any?) {
        if (channel == null) return
        runCatching { channel.javaClass.getMethod("dispose").invoke(channel) }
    }

    private fun fail(code: String): Boolean {
        logger(Log.WARN, code, null)
        return false
    }

    private companion object {
        const val THREAD_NAME = "FlymeFreeform-corner-system"
        val INPUT_MONITOR_CLASS: Class<*> = Class.forName("android.view.InputMonitor")
    }
}
