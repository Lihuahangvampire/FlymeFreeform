/*
 * FlymeFreeform — 通用「应用多选」页（COUI 17 重写）。
 *
 * 自动贴边名单、只屏蔽指定应用、内容拖拽白名单、联系人条名单共用这一页：
 * 标题、候选列表、已选集合、勾选回调，别的一概不管。
 *
 * 外观上换成 CouiPage + 顶栏搜索胶囊（TopAppBarSearchBar 与 rememberTopAppBarSearchState 绑定，
 * 搜索不是另一页）；勾选即刻生效的行为、已选前置排序、工具伪包名清洗全部保留。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPage
import io.github.mangi.flymefreeform.ui.coui.isWideWindow
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * @author bomo 应用多选页。
 *
 * @param title 页面标题
 * @param selected 已选包名
 * @param canChange 设置是否可改（模块未连接时置灰）
 * @param onSelectedChange 每次勾选/取消都把完整新集合回调出去
 */
@Composable
internal fun AppPickerScreen(
    title: String,
    apps: List<InstalledLauncherApp>,
    selected: Set<String>,
    canChange: Boolean,
    recommended: Set<String> = emptySet(),
    onBack: () -> Unit,
    onSelectedChange: (Set<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    // 顶栏搜索胶囊与 bar 共用一个状态，展开/收起走 COUI 17 的那套过渡。
    val searchState = rememberTopAppBarSearchState(searchActive)
    // @author bomo 两处必须做在前面的清洗，否则勾选会「一次全亮、计数只加一」：
    // 1. 侧边栏工具共享伪包名 [ModulePreferences.TOOL_PACKAGE]，多个工具在图里是同一个包名；
    //    而名单存的是包名，勾一个等于勾了全部工具，且它们不是可启动应用，本就不该出现在名单里。
    // 2. 少数应用有多个 launcher activity，按包名去重后一个应用只留一条。
    val pickableApps =
        remember(apps) {
            apps
                .filterNot { ModulePreferences.isToolComponent(it.component) }
                .distinctBy { it.component.packageName }
        }
    val candidates =
        remember(pickableApps, query) {
            if (query.isBlank()) {
                pickableApps
            } else {
                pickableApps.filter {
                    it.label.contains(query, ignoreCase = true) ||
                        it.component.packageName.contains(query, ignoreCase = true)
                }
            }
        }
    // @author bomo 已选的应用排前面。排序基准取「进页面那一刻」的已选集合：
    // 如果跟着每次勾选即时重排，被点的条目会立刻从指头下面弹到顶部，连点就会勾错下一个。
    // 退出再进来（或列表重新加载）时才按最新选择重排。
    val pinnedAtEntry = remember(pickableApps) { selected }
    val (picked, others) = candidates.partition { it.component.packageName in pinnedAtEntry }
    // 推荐应用（内置聊天应用清单）排在普通应用前面，让用户不用翻半屏才找到 QQ/微信。
    val (rec, rest) = others.partition { it.component.packageName in recommended }
    val ordered = picked + rec + rest

    CouiPage(
        title = title,
        onBack = onBack,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searchActive,
                onExpandedChange = { expanded ->
                    searchActive = expanded
                    // 收起时清空关键词，下次进来是完整列表。
                    if (!expanded) query = ""
                },
                cancelText = stringResource(R.string.action_cancel),
                label = stringResource(R.string.search_apps_placeholder),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        },
    ) {
        item(key = "picker_list") {
            CouiCardGroup {
                if (ordered.isEmpty()) {
                    item(key = "picker_no_match") {
                        BasicComponent(
                            title = stringResource(R.string.no_matching_apps),
                            enabled = false,
                        )
                    }
                } else {
                    ordered.forEach { app ->
                        item(key = app.component.packageName) {
                            val checked = app.component.packageName in selected
                            BasicComponent(
                                title = app.label,
                                summary =
                                    if (app.component.packageName in recommended) {
                                        app.component.packageName + " · " +
                                            stringResource(R.string.app_picker_recommended)
                                    } else {
                                        app.component.packageName
                                    },
                                startAction = { PickerAppIcon(app) },
                                endActions =
                                    if (checked) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = COUITheme.colorScheme.primary,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                enabled = canChange,
                                onClick = {
                                    val updated =
                                        if (checked) {
                                            selected - app.component.packageName
                                        } else {
                                            selected + app.component.packageName
                                        }
                                    onSelectedChange(updated)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerAppIcon(app: InstalledLauncherApp) {
    Image(
        bitmap = app.icon.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
    )
}
