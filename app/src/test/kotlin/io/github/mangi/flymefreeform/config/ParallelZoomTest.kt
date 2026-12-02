package io.github.mangi.flymefreeform.config

import io.github.mangi.flymefreeform.config.ParallelZoom.Decision
import io.github.mangi.flymefreeform.config.ParallelZoom.FullscreenTask
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * @author bomo 平行小窗的判定。
 *
 * 全部是「同一个应用、停在全屏的某一页」这一种输入的变体：
 * 只有「栈顶不是启动 Activity」才另开小窗，其余一律走原来的原地缩成小窗。
 */
class ParallelZoomTest {
    private val pkg = "com.tencent.mm"
    private val launcher = "com.tencent.mm.ui.LauncherUI"

    private fun decide(
        enabled: Boolean = true,
        launcherClass: String? = launcher,
        task: FullscreenTask? = FullscreenTask(pkg, 42, "com.tencent.mm.plugin.sns.ui.SnsTimeLineUI"),
        packageName: String = pkg,
    ): Decision = ParallelZoom.decide(enabled, packageName, launcherClass, task)

    @Test
    fun secondaryPageSplits() {
        assertEquals(Decision.Parallel, decide())
    }

    @Test
    fun mainPageDoesNotSplit() {
        assertEquals(Decision.Normal, decide(task = FullscreenTask(pkg, 42, launcher)))
    }

    @Test
    fun disabledAlwaysNormal() {
        assertEquals(Decision.Normal, decide(enabled = false))
    }

    @Test
    fun noTaskMeansNormal() {
        assertEquals(Decision.Normal, decide(task = null))
    }

    @Test
    fun otherPackageIsIgnored() {
        assertEquals(
            Decision.Normal,
            decide(task = FullscreenTask("com.tencent.mobileqq", 42, "com.tencent.mobileqq.activity.SplashActivity")),
        )
    }

    @Test
    fun unknownLauncherClassMeansNormal() {
        assertEquals(Decision.Normal, decide(launcherClass = null))
        assertEquals(Decision.Normal, decide(launcherClass = "  "))
    }

    @Test
    fun unknownTopClassMeansNormal() {
        assertEquals(Decision.Normal, decide(task = FullscreenTask(pkg, 42, null)))
    }

    @Test
    fun shortAndFullClassNamesAreEquivalent() {
        // getTasks 与 ComponentName 对同一个类的写法不同，不能因此判成「二级页」。
        assertEquals(
            Decision.Normal,
            decide(
                launcherClass = "com.tencent.mm/.ui.LauncherUI",
                task = FullscreenTask(pkg, 42, "com.tencent.mm.ui.LauncherUI"),
            ),
        )
        assertEquals(
            Decision.Normal,
            decide(launcherClass = ".ui.LauncherUI", task = FullscreenTask(pkg, 42, launcher)),
        )
    }

    @Test
    fun differentClassesWithSameSimpleNameStayNormal() {
        // 只是简单类名相同就当作主界面：判错的代价是「退回普通开窗」，不会误开两份。
        assertEquals(
            Decision.Normal,
            decide(task = FullscreenTask(pkg, 42, "com.tencent.mm.other.LauncherUI")),
        )
    }
}
