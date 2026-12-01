package android.view;

import android.os.Looper;

/**
 * 编译期桩：framework 隐藏类，运行时由 bootclasspath 提供。
 *
 * 只声明本项目实际使用的成员，签名必须与 AOSP 一致：
 * 构造 (InputChannel, Looper)、onInputEvent(InputEvent[, int])、finishInputEvent(InputEvent, boolean)。
 *
 * 同时声明单参/双参两个 onInputEvent：Android 14 起框架改为调双参版本（内部再转单参），
 * 老版本只调单参。两版都写上，运行时不论走哪条都会落到我们的实现；
 * 若某版本不存在双参方法，多出来的这个 override 只是一段永不执行的代码，不影响加载。
 */
public abstract class InputEventReceiver {
    public InputEventReceiver(InputChannel channel, Looper looper) {}

    public void onInputEvent(InputEvent event, int displayId) {}

    public void onInputEvent(InputEvent event) {}

    public final void finishInputEvent(InputEvent event, boolean handled) {}

    public void dispose() {}
}
