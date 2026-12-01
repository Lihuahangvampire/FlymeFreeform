package android.view;

/**
 * 编译期桩：framework 隐藏类，运行时由 bootclasspath 提供。
 *
 * 只声明本项目实际调用的成员，签名必须与 AOSP 一致，否则运行期会 NoSuchMethodError。
 * 该模块仅以 compileOnly 方式参与编译，产物不会被打进 APK。
 */
public final class InputChannel {
    public void dispose() {}
}
