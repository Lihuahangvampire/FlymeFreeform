# PLAN_0.3.1 附表（逐节点证据）

> 由 `tools/emit-plan-tables.ps1` 从 `PLAN_0_3_1.json` 生成，不手写、不摘要。
> 证据列 = 在本仓 `app/src/main` 全树检索该节点参数键 / 词表得到的**首个命中**位置；
> 「缺失」= 未命中，按本报告 §2 的口径即「需人工确认是否真缺」，不等于功能一定没有。

节点总数 149；去重后 149（分组头 28 / 原子项 121）；重复 id 0 组。

## 表 2 · 缺失表（方案已列、检索未命中）（74 项）

| id | 页 | 标题 | 参数 | 批次 | 冻结 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| m-t1 | p-menu | 左 / 右角独立开关（含独立两侧模式） | 右侧 | 左侧 | 双侧 | 独立两侧（左右配不同应用） | P1 | 是 | — |
| m-t3 | p-menu | 触发弧宽 4–24dp | corner_arc_width_dp · 4–24dp（默认 12dp） | P1 | 是 | — |
| m-t4 | p-menu | 热区形状：扇形 / 三角形 | 扇形（四分之一圆）| 三角形 | P1 | 是 | — |
| m-t6 | p-menu | 仅手势导航生效 | 三键导航下自动避让，防止与底栏冲突 | P1 | 是 | — |
| m-l3 | p-menu | 扇形张角 48°–84° / 朝向 -5°~+5° | K_FLY_ANGLE (默认 74°) · K_FLY_DIR (默认 0°) | P1 | 是 | — |
| m-l4 | p-menu | 展开 100–1000ms / 收回 100–1000ms | 默认 380 / 500ms · 跟随系统动画时长缩放 | P1 | 是 | — |
| m-l6 | p-menu | 165Hz 逐帧动画 | 匹配高刷屏逐帧插值 | P1 | 是 | — |
| m-f1 | p-menu | 跟手滑选 + 选中放大（9% / 12%） | 图标跟手平滑放大 | P1 | 是 | — |
| m-f2 | p-menu | 选中圈厚度 / HSV 自由配色 | 自定义选中环粗细与 HSV 色彩 | P1 | 是 | — |
| m-f3 | p-menu | 轮盘滑选触觉震动（开关 + 强度 10–100） | radial_vibrate_enabled_v1 + 强度 10–100（默认 60） | P1 | 是 | — |
| m-f4 | p-menu | 流光 · 呼吸 · 选中外顶特效 | 各自独立开关与幅度调节（流光独立子页） | P1 | 是 | — |
| m-r3 | p-menu | 内外环独立数据源与间距（0–60%） | 内外环各自选「固定/最近」· 间距 0–60%（默认 24%） | P1 | 是 | — |
| m-m1 | p-menu | 自绘 / 原生 双模式 | 自绘高自由度面板 | 复用智能侧边栏「全部」 | P1 | 是 | — |
| m-m2 | p-menu | 缩放 50–100% 自动贴边 / 宽高圆角偏移 | flyna_panel_scale (默认 85%) 贴呼出侧 + 自绘宽高/圆角/偏移 | P1 | 是 | — |
| m-m3 | p-menu | A–Z 索引 + GB2312 拼音全库 + 名称搜索 | 完整中文拼音首字母检索 | P1 | 是 | — |
| m-m5 | p-menu | 防键盘顶起 · 滑停三个点 0.7s 呼出 | 弹出输入法不顶起面板；回桌面/上滑自动收起；停靠三点 0.7s 呼出 | P1 | 是 | — |
| w-p1 | p-win | 突破任意应用小窗限制 | zoomAllowAnyApp · 允许任意 App 以自由浮窗启动 | P3-A | — | — |
| w-p4 | p-win | 四态智能分流（全屏→小窗→迷你→贴边） | 全屏变小窗、小窗收迷你、迷你复小窗、贴边保持原样 | P3-A | — | — |
| w-p5 | p-win | 禁用浮窗名单（ZoomExcluded） | 名单内应用不应用小窗增强逻辑 | P3-A | — | — |
| w-g1 | p-win | 关闭方式（关 / 单击窗外 / 双击窗外 / 轻击横条） | 轻击横条不扩展触摸区、不拦窗外点击透传 | P3-A | — | — |
| w-g2 | p-win | 独立每帧跟手小白条 + 双击逻辑 | 隐藏原生条换独立手柄（横屏贴左右）；双击可选关闭/横屏全屏/全开 | P3-A | — | — |
| w-g3 | p-win | 上滑横条转迷你（快速上滑 / 轻滑两档） | 三选一：关闭 | 快速上滑 | 轻微上滑 | P3-A | — | — |
| w-g4 | p-win | 长按静音（0.5s & ≤40px 位移容差） | 可见区长按 0.5s 仅静音当前窗口所属应用，再长按恢复 | P3-A | — | — |
| w-g5 | p-win | 迷你窗长按放大 135% / 记位置 / 停靠角 | 放大 135% + 记住拖放坐标 + 默认落点(系统/左上/左下/右下) | P3-A | — | — |
| w-g6 | p-win | 左右边缘外拉松手变全屏 | 默认仅下拉底部全屏，开启后左右边外拉松手变全屏 | P3-A | — | — |
| w-g8 | p-win | 冗余元素清理与屏蔽 C17 两侧边缘拖动 | 含 3 开关：隐藏顶三点 / 隐藏底角缩放 / 屏蔽 C17 左右边误触缩放 | P3-A | — | — |
| w-g8-1 | p-win | 隐藏小窗顶部三个点 | oupao_cap_clean · 禁用菜单弹窗 | P3-A | — | — |
| w-g8-2 | p-win | 隐藏左右下角缩放手柄 | oupao_corner_off · 禁用底角拖拽 | P3-A | — | — |
| w-g8-3 | p-win | 屏蔽 C17 小窗两侧边缘拖动 | oupao_no_side_drag · 保留顶/底/角手柄 | P3-A | — | — |
| w-g9 | p-win | 横屏关闭后恢复默认大小 | oupao_zoom_forget_size · 下次打开恢复默认尺寸 | P3-A | — | — |
| w-d4 | p-win | 自动贴边名单（AutoDock） | 名单应用全屏上滑回桌面自动收成贴边浮标继续运行 | P3-A | — | — |
| w-d6 | p-win | 上滑不暂停 + 贴边/息屏播放分档 | 上滑不打断播放 + 仅贴边继续 / 仅息屏继续 / 全部开启 | P3-A | — | — |
| w-l1-4 | p-win | 跳转到系统设置 | K_LIGHT_JUMP_SETTINGS | P3-A | — | — |
| w-l1-6 | p-win | 分享至应用 | K_LIGHT_SHARE（回传类放行原厂） | P3-A | — | — |
| w-l1-7 | p-win | 文本操作（划词翻译/搜索） | K_LIGHT_TEXT | P3-A | — | — |
| w-l1-8 | p-win | 游戏内跳转 | K_LIGHT_GAME | P3-A | — | — |
| w-l3 | p-win | 登录 / 授权 / 选图 / 分享回传放行原厂 | 需回传结果的跨应用流程不改写 | P3-A | — | — |
| w-a1 | p-win | 便捷 / 自由双模式 + 新开默认最大 | oupao_dual_mode + oupao_open_max · 慢拖小白条切换自由态 | P3-A | — | — |
| w-a2 | p-win | Flyme 满铺小窗布局 | oupao_flyme_win · 内容向上铺到三点下方、向下铺到底边 | P3-A | — | — |
| w-a3 | p-win | 平行小窗（二级页保留） | oupao_split_win · 全屏朋友圈/公众号时另开主页小窗，返回不掉桌面 | P3-A | — | — |
| w-a4 | p-win | 小窗叠放自动向下错开 | oupao_zoom_cascade · 多窗打开依次错开防完全重叠 | P3-A | — | — |
| w-a5 | p-win | 小窗底部联系人头像栏（QQ/微信/TIM） | oupao_contact_bar · 窗口底部显示最近联系人直切会话 | P3-A | — | — |
| n-b1 | p-notif | 200 应用三列矩阵（气泡 / 信息 / 屏蔽横幅） | MAX=200 · 每应用独立三开关 + 一键全开关，分身独立成键直达聊天页 | P3-B | — | — |
| n-b2 | p-notif | 气泡 / 图标 / 角标比例（60–140% / 60–150% / 50–180%） | 三项比例各自独立微调（默认 100%） | P3-B | — | — |
| n-b3 | p-notif | 内容浮层预览 · 透明度 35–100% · 仅边缘显示 | 默认透明度 88%，显示时长 1–15s（随字数自适应） | P3-B | — | — |
| n-b4 | p-notif | 停留时长 3–60s（最右常驻）+ 到点三处理 | 超时后可选：贴边收起 | 原地变暗留置 | 直接消失（另支持只通知模式） | P3-B | — | — |
| n-b5 | p-notif | 队列展开 · 横竖屏分别记落点 · 拖动贴边 | 上滑或长按展开一排点哪条开哪条，横竖屏坐标独立记忆 | P3-B | — | — |
| n-b6 | p-notif | 关闭手势（双击关闭 vs 上下滑手势） | 双击关闭与上下滑（切换消息/上滑关/下滑关/上下滑都关）互斥 | P3-B | — | — |
| n-d1 | p-notif | 跳过当前前台应用 / 游戏模式 / 锁屏息屏 | 三项独立开关（均默认开启） | P3-B | — | — |
| n-s2 | p-notif | 滚动轮数 1–5 轮 / 速度 40–300 px/s | 默认 1 轮 · 150 px/s | P3-B | — | — |
| n-x1 | p-notif | 长按收入收纳箱 + 自动收纳静默通知 | NotifBox / NotifBoxRules | P3-B | — | — |
| n-g1 | p-notif | 手电筒关闭 / 新装应用一键打开 | 默认开启（受建议总开关控制） | P3-B | — | — |
| n-g2 | p-notif | 耳机连接推荐音乐（含自定义/隐藏音乐列表） | oupao_sug_music + Page 3 自定义/隐藏包名 | P3-B | — | — |
| n-g3 | p-notif | 剪贴板本机识别（电话/链接/地址/快递/口令/浏览器） | Free 实体识别 + Oupao 口令识别与无匹配走浏览器兜底 | P3-B | — | — |
| n-g4 | p-notif | 浏览网页建议打开原应用（Via / 欢太） | oupao_sug_web · 可选作用域 | P3-B | — | — |
| n-g5 | p-notif | 临时常亮（退出应用 / 固定 15 分钟 / 息屏恢复） | 融合 Oupao、Flyna(15min) 与 Free(至息屏) 三档 + 不贴边开关 | P3-B | — | — |
| n-g6 | p-notif | 可视化拖拽编辑建议气泡位置 | 拖动预览气泡保存屏幕落点 | P3-B | — | — |
| s-r1 | p-sys | 多任务隐藏小窗 / 迷你窗卡片 | 应用本身照常运行，避免误划杀后台 | P3-C | — | — |
| s-r2 | p-sys | 重启后静默清空最近任务列表 | oupao_recents_clear_boot（下次重启生效，不影响数据） | P3-C | — | — |
| s-r3 | p-sys | 全屏上滑转浮窗热区加宽（去掉分屏） | oupao_rapid_wide · 任意松手直接进浮窗 | P3-C | — | — |
| s-r4 | p-sys | 屏蔽原生侧边栏滑动（保留中转站） | oupao_sidebar_noswipe · 「更多→工具→中转站」照常可用 | P3-C | — | — |
| s-g1 | p-sys | 侧滑扩展模式（关闭 / 小窗 / 更多） | predictiveBackMode · 全屏↔小窗互切或直接打开起手侧更多面板 | P3-C | — | — |
| s-g2 | p-sys | 触发距离 16–200dp + 下拉 ±20° 角度门限 | 默认 100dp · 下拉需接近竖直防误触，未滑够原样走返回 | P3-C | — | — |
| s-i1 | p-sys | 索引条呼出位置（右/左/两侧）与全局/桌面范围 | Cfg.idxSide() + oupao_idx_global | P3-C | — | — |
| s-i2 | p-sys | 拼音排序 + ★ 停留 2 秒呼出固定应用面板 | 拼音分组排序，停留在顶部 ★ 2 秒联动固定面板 | P3-C | — | — |
| s-gm2 | p-sys | 游戏内屏蔽字母索引条 | oupao_idx_game | P3-C | — | — |
| s-gm3 | p-sys | 游戏内屏蔽即时建议气泡 | oupao_game_block_sug | P3-C | — | — |
| s-gm4 | p-sys | 游戏内屏蔽消息通知气泡 | skipInGameMode（默认开） | P3-C | — | — |
| s-l1 | p-sys | 锁屏数字键盘滑动输入密码 | oupao_keyguard_slide（默认关）· 连续划过数字，删除/确认照旧点按 | P3-C | — | — |
| g-r3 | p-gen | 钩子安装汇总（ok / fail + 原因码） | 直观展示各进程 Hook 命中状态，便于快速排障 | P2 | — | — |
| g-g1 | p-gen | 横屏 / 键盘弹出 / 锁屏息屏自动暂停 | 三项独立保护，离开状态自动恢复 | P2 | — | — |
| g-g2 | p-gen | 全局前台黑名单（Blacklist） | 名单应用在前台时模块全部功能停用，离开恢复 | P2 | — | — |
| g-t1 | p-gen | 浅色 / 深色 / 跟随系统 + 纯黑 OLED 背景 | COUI 2.1.0 + theme_pure_black_title | P2 | — | — |
| g-t2 | p-gen | Monet 动态取色 · 5 调色盘 · 8 强调色 · 玻璃模糊 | 色调/中性/鲜艳/表现/单色 + 8 强调色 + 液态玻璃模糊开关 | P2 | — | — |

## 表 4 · 优化表候选（已命中，需逐项核「已实现 / 落后上游」）（47 项）

| id | 页 | 标题 | 参数 | 批次 | 冻结 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| p-menu | p-menu | 呼出菜单 | 大类总闸 · 含呼出方式、外观动效、选中反馈、内外圈、悬停、更多面板、四象限档案与聚合支付 | P0 | — | — |
| m-t2 | p-menu | 触发弧长 24–160dp（拖动实时示意） | corner_trigger_range_dp · 24–160dp（默认 84dp） | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/config/ModulePreferences.kt:11 |
| m-t5 | p-menu | 命中范围 40–220dp + 圆内精准命中 | radialHitRangeDp (40–220dp) + Flyme 262dp/50dp 圆内命中 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32 |
| m-l1 | p-menu | 图标大小 32–56dp | radialIconSize · 32–56dp（拖动实时预览） | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32 |
| m-l2 | p-menu | 扇形大小 70–140% | radialRadiusPercent · 70–140% | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32 |
| m-l5 | p-menu | 背景：左压暗 ↔ 右系统实时模糊（最高 100dp） | backdropLevel · 居中无处理，选中应用瞬间让开 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/coui/CouiPage.kt:81 |
| m-r1 | p-menu | 外圈 6 格 + 长按拖动排序 + 去重 | 外圈 6 格固定，未满自动补齐最近使用，与内圈去重 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/PinnedAppsScreen.kt:226 |
| m-r2 | p-menu | 内圈滚动循环（不限数量 / 外6内5互锁） | 支持经典外6内5互锁或内圈无限滚动循环 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/PinnedAppsScreen.kt:523 |
| m-r4 | p-menu | 分身角标 · 侧边栏工具混排 | 支持分身直达实例与侧边栏工具混排 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/contacts/ContactBarController.kt:1108 |
| m-r5 | p-menu | 聚合支付二级扇形页（≤4 项动作） | oupao_pay_on · 点击进入二级扇形页选最多 4 个扫码/付款动作 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/window/PayPanelPage.kt:68 |
| m-h1 | p-menu | 悬停超时 0–2s（0.25 步进）与松手挂起 | 松手不收起可继续滑动点选；切多任务/通知/桌面自动收起 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:307 |
| m-h2 | p-menu | 悬停消失超时 | 无操作自动收回时长 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:100 |
| m-h3 | p-menu | 内圈惯性阻尼 + 立体感 | 阻尼百分比调节 + 立体视觉开关 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/SettingsCards.kt:281 |
| m-m4 | p-menu | 前四工具固定 · 最近扩至 12 项 · 分身去重 | SidebarToolOrder 固定前 4 工具，分身带角标不与收藏重复 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/SidebarProtocol.kt:9 |
| m-p1 | p-menu | 左外 / 左内 / 右外 / 右内 独立应用表 | 四个象限各自维护独立快捷列表，一键切换档案 | P1 | 是 | app/src/main/kotlin/io/github/mangi/flymefreeform/window/PayPanelPage.kt:68 |
| p-win | p-menu | 小窗 | 大类总闸 · 本轮 P3-A 优先落地，四批次推进 | P0 | — | — |
| w-p2 | p-win | 小窗数量上限 1–12（上限=1 串行模式） | zoomMaxWindowCount · 1=Flyme串行不贴边直接关最旧；≥2解除原生上限 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteEvents.kt:9 |
| w-p3 | p-win | 迷你窗不占额度 + 超额只关最旧普通窗 | autoCloseWindow · 迷你窗始终保留不参与裁决 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteEvents.kt:9 |
| w-g7 | p-win | 横条沉浸（不占位、应用不下沉） | externalHandleEnabled · 隐藏全面屏条、底条与顶三点，触摸浮现 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsWindowFormSwitch.kt:4 |
| w-d1 | p-win | 贴边挂机保活（含锁屏后台网络豁免） | floatKeepAlive · 收成浮标保持前台运行不暂停、锁屏不断网（耗电上升） | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98 |
| w-d2 | p-win | 浮标数量上限 1–12 个 | floatHandleMaxCount · 最多 12 个同时挂机浮标 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98 |
| w-d3 | p-win | 4dp 贴边极简白条（长按恢复图标） | floatHandleWhiteBar · 4dp 宽距边 8dp，2s 变淡，长按拖动恢复图标 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98 |
| w-d5 | p-win | 横屏默认停靠位置（跟随 / 左 / 右） | zoomLandscapeSide · 横屏开窗停靠侧 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/coui/CouiPage.kt:92 |
| w-l1-1 | p-win | 竖屏打开通知 | zoomLaunchNotice / K_LIGHT_NOTIF_PORT | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7 |
| w-l1-2 | p-win | 横屏打开通知（点横幅自动收起） | zoomLaunchHeadsUp / K_LIGHT_NOTIF_LAND | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7 |
| w-l1-3 | p-win | 控制中心（含长按） | zoomLaunchControlCenter / K_LIGHT_QS | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7 |
| w-l1-5 | p-win | 应用间跳转 | zoomLaunchInterApp / K_LIGHT_JUMP_THIRD | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7 |
| w-l1-9 | p-win | 剪贴板触发跳转 | zoomLaunchClipboard | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7 |
| w-l2 | p-win | 按「应用 × 场景」精细排除列表 | ZoomSceneExcludedScreen · 单应用按场景勾选保留全屏 | P3-A | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/StatusTickerController.kt:72 |
| p-notif | p-menu | 通知 | 大类总闸 · 气泡通知、免打扰、状态栏滚动与音乐歌词、收纳箱、即时建议 | P0 | — | — |
| n-s1 | p-notif | 状态栏整行横向滚动开关 | statusScrollEnabled · 「应用 · 标题正文」整行滚动，短文本静止 | P3-B | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/HeadsUpSilenceHook.kt:248 |
| n-s3 | p-notif | 过滤名单（主应用与分身分开列） | StatusScrollFilterScreen · 屏蔽下载进度/营销通知进状态栏 | P3-B | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/HeadsUpSilenceHook.kt:6 |
| n-s4 | p-notif | 状态栏音乐歌词（10–20dp + 酷狗 Flyme 伪装） | oupao_status_lyrics + 字号 10–20dp（默认 14dp），支持 ticker & lyricI… | P3-B | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/StatusTickerController.kt:292 |
| n-x2 | p-notif | 注入「设置 → 通知与控制中心 → 通知收纳」 | com.oplus.notificationmanager 可选作用域注入并支持直跳 | P3-B | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/FloatHandleMuteHook.kt:22 |
| p-sys | p-menu | 系统增强 | 大类总闸 · 多任务、侧滑扩展、全局索引、游戏屏蔽、锁屏与电源、内容拖拽 | P0 | — | — |
| s-r5 | p-sys | 移除应用启动遮罩（非必要不建议） | oupao_no_splash（默认关）· 跳过 Splash 预览遮罩 | P3-C | — | app/src/main/kotlin/io/github/mangi/flymefreeform/config/ParallelZoom.kt:14 |
| s-gm1 | p-sys | 游戏内屏蔽底角轮盘菜单 | oupao_game_block / pauseInGameMode | P3-C | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:785 |
| s-l2 | p-sys | 电源菜单自绘「软重启」按钮 | PowerMenu / SoftReboot（默认关）· 长按电源键关机页注入 | P3-C | — | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:133 |
| s-o1 | p-sys | 按应用内容拖拽白名单解锁 | DragUnlockScreen · 默认空即关，仅对名单应用解除拖拽限制 | P3-C | — | app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:140 |
| s-o2 | p-sys | 隐藏「更多」面板指定应用 | PanelHidden · 仅影响面板展示，不改侧边栏原配置 | P3-C | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:50 |
| p-gen | p-menu | 通用 | 无大类总闸 · 模块总开关、运行状态、环境门禁、主题外观、名单与运维诊断 | P0 | — | — |
| g-r1 | p-gen | 模块总开关与远程配置热同步 | libxposed API 102 远程 SharedPreferences，关闭保留通道、修改即时生效 | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteHookInstaller.kt:4 |
| g-r2 | p-gen | 分级作用域清单（必需 5 + 可选扩展） | 必需：system / systemui / launcher / smartsidebar / pscanvas；可选… | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:2 |
| g-o1 | p-gen | 配置 JSON 导出 / 导入备份 | Kotlinx Serialization JSON 一键备份全部参数与名单 | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/apps/LauncherAppRepository.kt:25 |
| g-o2 | p-gen | 日志等级 + 8MB 循环上限 + 一键打包导出 | /data/system/oupao.log 上限 8MB，按需开启详细日志 | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:2 |
| g-o3 | p-gen | 控制中心快捷磁贴 / 隐藏桌面图标 | SettingsTileService 快捷磁贴 + LauncherAlias 隐藏桌面图标 | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:7 |
| g-o4 | p-gen | 更新检查（同签名覆盖）/ 关于 / GPL-3.0 许可 | UpdateOverlay + AboutScreen + 同签名覆盖保留设置 | P2 | — | app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:309 |

## 重复 id

