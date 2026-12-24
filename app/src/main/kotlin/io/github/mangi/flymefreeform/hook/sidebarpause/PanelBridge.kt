package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log

/**
 * 直接调用 OPPO 智能侧边栏面板服务，绕过系统侧滑返回，实现「内滑停顿后从手指位置弹出面板」。
 * 协议移植自 SidebarPause（AIDL: com.oplus.smartsidebar.aidl.ISideBarUiServiceHandler，事务码 2）。
 */
internal object PanelBridge {
    private const val TAG = "SidebarPause"
    private const val ACTION = "oplus.intent.action.EDGE_PANEL_UI_SERVICE"
    private const val PACKAGE = "com.coloros.smartsidebar"
    private const val DESCRIPTOR = "com.oplus.smartsidebar.aidl.ISideBarUiServiceHandler"
    private const val TRANSACTION_SHOW = 2

    private var binder: IBinder? = null
    private var binding = false
    private var connection: ServiceConnection? = null

    private var pendingRect: Rect? = null
    private var pendingVelocity = 0f
    private var pendingDensity = 1f
    private var pendingShow = true

    @JvmStatic
    fun show(context: Context?, rect: Rect?, velocityX: Float, log: (String) -> Unit) =
        request(context, rect, velocityX, true, log)

    @JvmStatic
    fun dismiss(context: Context?, rect: Rect?, log: (String) -> Unit) =
        request(context, rect, 0f, false, log)

    private fun request(
        rawContext: Context?,
        rect: Rect?,
        velocityX: Float,
        show: Boolean,
        log: (String) -> Unit,
    ) {
        if (rawContext == null || rect == null) return
        val context = rawContext.applicationContext ?: rawContext
        val current = binder
        if (current != null && current.isBinderAlive) {
            send(current, rect, velocityX, show, density(context), log)
            return
        }
        pendingRect = Rect(rect)
        pendingVelocity = velocityX
        pendingDensity = density(context)
        pendingShow = show
        Log.i(TAG, (if (show) "panel show" else "panel dismiss") + " queued until service connects")
        bind(context, log)
    }

    private fun density(context: Context): Float =
        runCatching { context.resources.displayMetrics.density }.getOrDefault(1f).coerceAtLeast(1f)

    @Synchronized
    private fun bind(context: Context, log: (String) -> Unit) {
        if (binding || binder?.isBinderAlive == true) return
        binding = true
        val appContext = context
        val conn =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    synchronized(PanelBridge::class.java) {
                        binder = service
                        binding = false
                        Log.i(TAG, "sidebar UI service connected")
                        val rect = pendingRect
                        if (service != null && rect != null) {
                            val velocity = pendingVelocity
                            val show = pendingShow
                            val density = pendingDensity
                            pendingRect = null
                            Handler(Looper.getMainLooper()).postDelayed(
                                { send(service, rect, velocity, show, density, log) },
                                520L,
                            )
                        }
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    synchronized(PanelBridge::class.java) {
                        binder = null
                        binding = false
                    }
                }

                override fun onBindingDied(name: ComponentName?) {
                    synchronized(PanelBridge::class.java) {
                        binder = null
                        binding = false
                    }
                    runCatching { appContext.unbindService(this) }
                }

                override fun onNullBinding(name: ComponentName?) {
                    synchronized(PanelBridge::class.java) { binding = false }
                }
            }
        connection = conn
        val intent = Intent(ACTION).setPackage(PACKAGE)
        try {
            Log.i(TAG, "binding sidebar UI service")
            val ok = context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!ok) {
                binding = false
                log("PANEL_BIND_FALSE")
            }
        } catch (t: Throwable) {
            binding = false
            log("PANEL_BIND_FAILED ${t.javaClass.simpleName}")
        }
    }

    private fun send(
        target: IBinder,
        rect: Rect?,
        velocityX: Float,
        show: Boolean,
        density: Float,
        log: (String) -> Unit,
    ) {
        val bundle =
            Bundle().apply {
                putParcelable("showRect", if (rect == null) Rect() else Rect(rect))
                putFloat("cornerRadius", 24f * density)
                putInt("backgroundColor", 0)
                putInt("strokeColor", 0)
                putFloat("strokeWidth", 0f)
                putFloat("velocityX", velocityX)
                putBoolean("showState", show)
                putLong("gestureIconDismissTime", 400L)
            }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeTypedObject(bundle, 0)
            if (!target.transact(TRANSACTION_SHOW, data, reply, 0)) {
                log("PANEL_TRANSACT_FALSE")
                return
            }
            reply.readException()
            Log.i(TAG, if (show) "sidebar panel transact ok" else "sidebar dismiss transact ok")
        } catch (t: Throwable) {
            log("PANEL_REQUEST_FAILED ${t.javaClass.simpleName}")
            synchronized(PanelBridge::class.java) { binder = null }
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}