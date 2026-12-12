# PLAN_0.3.1（由 0.3.0 方案 149 节点重建）

状态口径：`已有实现（待核）` = 在源码里命中该节点的参数键或同名符号；`缺失` = 一个字都搜不到；`分组头` = 分组/底栏页，不单独判实现。
冻结区：`m-*`（呼出菜单整域）只做回归，不并入上游更新。

## p-menu
### [p-menu] 呼出菜单（底栏页）
### [m-trig] 呼出方式（分组）
- m-t1 左 / 右角独立开关（含独立两侧模式） · 单选 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-t2 触发弧长 24–160dp（拖动实时示意） · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/config/ModulePreferences.kt:11
- m-t3 触发弧宽 4–24dp · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-t4 热区形状：扇形 / 三角形 · 单选 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-t5 命中范围 40–220dp + 圆内精准命中 · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32
- m-t6 仅手势导航生效 · 开关 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
### [m-look] 扇形外观（分组）
- m-l1 图标大小 32–56dp · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32
- m-l2 扇形大小 70–140% · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/RadialGateCard.kt:32
- m-l3 扇形张角 48°–84° / 朝向 -5°~+5° · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-l4 展开 100–1000ms / 收回 100–1000ms · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-l5 背景：左压暗 ↔ 右系统实时模糊（最高 100dp） · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/coui/CouiPage.kt:81
- m-l6 165Hz 逐帧动画 · 内置引擎 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
### [m-fb] 选中反馈（分组）
- m-f1 跟手滑选 + 选中放大（9% / 12%） · 开关 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-f2 选中圈厚度 / HSV 自由配色 · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-f3 轮盘滑选触觉震动（开关 + 强度 10–100） · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-f4 流光 · 呼吸 · 选中外顶特效 · 开关 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
### [m-ring] 内外圈与聚合支付（分组）
- m-r1 外圈 6 格 + 长按拖动排序 + 去重 · 多选名单 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/PinnedAppsScreen.kt:226
- m-r2 内圈滚动循环（不限数量 / 外6内5互锁） · 多选名单 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/PinnedAppsScreen.kt:523
- m-r3 内外环独立数据源与间距（0–60%） · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-r4 分身角标 · 侧边栏工具混排 · 内置引擎 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/contacts/ContactBarController.kt:1108
- m-r5 聚合支付二级扇形页（≤4 项动作） · 多选名单 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/window/PayPanelPage.kt:68
### [m-hov] 悬停与惯性（分组）
- m-h1 悬停超时 0–2s（0.25 步进）与松手挂起 · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:307
- m-h2 悬停消失超时 · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:100
- m-h3 内圈惯性阻尼 + 立体感 · 滑块 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/SettingsCards.kt:281
### [m-more] 更多面板（分组）
- m-m1 自绘 / 原生 双模式 · 单选 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-m2 缩放 50–100% 自动贴边 / 宽高圆角偏移 · 滑块 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-m3 A–Z 索引 + GB2312 拼音全库 + 名称搜索 · 内置引擎 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
- m-m4 前四工具固定 · 最近扩至 12 项 · 分身去重 · 内置引擎 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/SidebarProtocol.kt:9
- m-m5 防键盘顶起 · 滑停三个点 0.7s 呼出 · 开关 · 状态=缺失 · 批次=P1 · 冻结=True · 证据=空
### [m-prof] 四象限配置档案（分组）
- m-p1 左外 / 左内 / 右外 / 右内 独立应用表 · 多选名单 · 状态=已有实现（待核） · 批次=P1 · 冻结=True · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/window/PayPanelPage.kt:68
### [p-win] 小窗（底栏页）
### [p-notif] 通知（底栏页）
### [p-sys] 系统增强（底栏页）
### [p-gen] 通用（底栏页）
## p-win
### [w-pol] 开窗策略（分组）
- w-p1 突破任意应用小窗限制 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-p2 小窗数量上限 1–12（上限=1 串行模式） · 滑块 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteEvents.kt:9
- w-p3 迷你窗不占额度 + 超额只关最旧普通窗 · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteEvents.kt:9
- w-p4 四态智能分流（全屏→小窗→迷你→贴边） · 内置引擎 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-p5 禁用浮窗名单（ZoomExcluded） · 多选名单 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
### [w-ges] 窗口手势与小白条（分组）
- w-g1 关闭方式（关 / 单击窗外 / 双击窗外 / 轻击横条） · 单选 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g2 独立每帧跟手小白条 + 双击逻辑 · 单选 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g3 上滑横条转迷你（快速上滑 / 轻滑两档） · 单选 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g4 长按静音（0.5s & ≤40px 位移容差） · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g5 迷你窗长按放大 135% / 记位置 / 停靠角 · 单选 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g6 左右边缘外拉松手变全屏 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g7 横条沉浸（不占位、应用不下沉） · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsWindowFormSwitch.kt:4
- w-g8 冗余元素清理与屏蔽 C17 两侧边缘拖动 · 多选名单 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g8-1 隐藏小窗顶部三个点 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g8-2 隐藏左右下角缩放手柄 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g8-3 屏蔽 C17 小窗两侧边缘拖动 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-g9 横屏关闭后恢复默认大小 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
### [w-dock] 贴边与浮标（分组）
- w-d1 贴边挂机保活（含锁屏后台网络豁免） · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98
- w-d2 浮标数量上限 1–12 个 · 滑块 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98
- w-d3 4dp 贴边极简白条（长按恢复图标） · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:98
- w-d4 自动贴边名单（AutoDock） · 多选名单 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-d5 横屏默认停靠位置（跟随 / 左 / 右） · 单选 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/coui/CouiPage.kt:92
- w-d6 上滑不暂停 + 贴边/息屏播放分档 · 单选 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
### [w-lit] 轻量打开（9 场景）（分组）
### [w-l1] 9 大触发场景独立开关（分组）
- w-l1-1 竖屏打开通知 · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7
- w-l1-2 横屏打开通知（点横幅自动收起） · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7
- w-l1-3 控制中心（含长按） · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7
- w-l1-4 跳转到系统设置 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-l1-5 应用间跳转 · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7
- w-l1-6 分享至应用 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-l1-7 文本操作（划词翻译/搜索） · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-l1-8 游戏内跳转 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-l1-9 剪贴板触发跳转 · 开关 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:7
- w-l2 按「应用 × 场景」精细排除列表 · 多选名单 · 状态=已有实现（待核） · 批次=P3-A · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/StatusTickerController.kt:72
- w-l3 登录 / 授权 / 选图 / 分享回传放行原厂 · 内置引擎 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
### [w-adv] 进阶形态（分组）
- w-a1 便捷 / 自由双模式 + 新开默认最大 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-a2 Flyme 满铺小窗布局 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-a3 平行小窗（二级页保留） · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-a4 小窗叠放自动向下错开 · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
- w-a5 小窗底部联系人头像栏（QQ/微信/TIM） · 开关 · 状态=缺失 · 批次=P3-A · 冻结=False · 证据=空
## p-notif
### [n-bub] 气泡通知（分组）
- n-b1 200 应用三列矩阵（气泡 / 信息 / 屏蔽横幅） · 多选名单 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-b2 气泡 / 图标 / 角标比例（60–140% / 60–150% / 50–180%） · 滑块 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-b3 内容浮层预览 · 透明度 35–100% · 仅边缘显示 · 滑块 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-b4 停留时长 3–60s（最右常驻）+ 到点三处理 · 单选 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-b5 队列展开 · 横竖屏分别记落点 · 拖动贴边 · 内置引擎 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-b6 关闭手势（双击关闭 vs 上下滑手势） · 单选 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
### [n-dnd] 免打扰（分组）
- n-d1 跳过当前前台应用 / 游戏模式 / 锁屏息屏 · 多选名单 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
### [n-bar] 状态栏实时信息（滚动通知 + 音乐歌词）（分组）
- n-s1 状态栏整行横向滚动开关 · 开关 · 状态=已有实现（待核） · 批次=P3-B · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/HeadsUpSilenceHook.kt:248
- n-s2 滚动轮数 1–5 轮 / 速度 40–300 px/s · 滑块 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-s3 过滤名单（主应用与分身分开列） · 多选名单 · 状态=已有实现（待核） · 批次=P3-B · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/HeadsUpSilenceHook.kt:6
- n-s4 状态栏音乐歌词（10–20dp + 酷狗 Flyme 伪装） · 滑块 · 状态=已有实现（待核） · 批次=P3-B · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/notify/StatusTickerController.kt:292
### [n-box] 通知收纳箱（分组）
- n-x1 长按收入收纳箱 + 自动收纳静默通知 · 开关 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-x2 注入「设置 → 通知与控制中心 → 通知收纳」 · 动作 · 状态=已有实现（待核） · 批次=P3-B · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/FloatHandleMuteHook.kt:22
### [n-sug] 本机即时建议（分组）
- n-g1 手电筒关闭 / 新装应用一键打开 · 开关 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-g2 耳机连接推荐音乐（含自定义/隐藏音乐列表） · 多选名单 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-g3 剪贴板本机识别（电话/链接/地址/快递/口令/浏览器） · 多选名单 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-g4 浏览网页建议打开原应用（Via / 欢太） · 开关 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-g5 临时常亮（退出应用 / 固定 15 分钟 / 息屏恢复） · 单选 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
- n-g6 可视化拖拽编辑建议气泡位置 · 动作 · 状态=缺失 · 批次=P3-B · 冻结=False · 证据=空
## p-sys
### [s-rec] 多任务与桌面（分组）
- s-r1 多任务隐藏小窗 / 迷你窗卡片 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-r2 重启后静默清空最近任务列表 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-r3 全屏上滑转浮窗热区加宽（去掉分屏） · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-r4 屏蔽原生侧边栏滑动（保留中转站） · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-r5 移除应用启动遮罩（非必要不建议） · 开关 · 状态=已有实现（待核） · 批次=P3-C · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/config/ParallelZoom.kt:14
### [s-ges] 手势扩展（侧滑预测返回）（分组）
- s-g1 侧滑扩展模式（关闭 / 小窗 / 更多） · 单选 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-g2 触发距离 16–200dp + 下拉 ±20° 角度门限 · 滑块 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
### [s-idx] 全局字母索引条（分组）
- s-i1 索引条呼出位置（右/左/两侧）与全局/桌面范围 · 单选 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-i2 拼音排序 + ★ 停留 2 秒呼出固定应用面板 · 动作 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
### [s-game] 游戏模式（4 项细分屏蔽）（分组）
- s-gm1 游戏内屏蔽底角轮盘菜单 · 开关 · 状态=已有实现（待核） · 批次=P3-C · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/MiniWindowMute.kt:785
- s-gm2 游戏内屏蔽字母索引条 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-gm3 游戏内屏蔽即时建议气泡 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-gm4 游戏内屏蔽消息通知气泡 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
### [s-lp] 锁屏与电源（分组）
- s-l1 锁屏数字键盘滑动输入密码 · 开关 · 状态=缺失 · 批次=P3-C · 冻结=False · 证据=空
- s-l2 电源菜单自绘「软重启」按钮 · 开关 · 状态=已有实现（待核） · 批次=P3-C · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:133
### [s-oth] 内容拖拽与面板隐藏（分组）
- s-o1 按应用内容拖拽白名单解锁 · 多选名单 · 状态=已有实现（待核） · 批次=P3-C · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/ui/ControlScreen.kt:140
- s-o2 隐藏「更多」面板指定应用 · 多选名单 · 状态=已有实现（待核） · 批次=P3-C · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:50
## p-gen
### [g-run] 运行状态与热更新（分组）
- g-r1 模块总开关与远程配置热同步 · 开关 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/hook/zoom/WindowMuteHookInstaller.kt:4
- g-r2 分级作用域清单（必需 5 + 可选扩展） · 内置引擎 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:2
- g-r3 钩子安装汇总（ok / fail + 原因码） · 动作 · 状态=缺失 · 批次=P2 · 冻结=False · 证据=空
### [g-gate] 环境门禁与全局名单（分组）
- g-g1 横屏 / 键盘弹出 / 锁屏息屏自动暂停 · 多选名单 · 状态=缺失 · 批次=P2 · 冻结=False · 证据=空
- g-g2 全局前台黑名单（Blacklist） · 多选名单 · 状态=缺失 · 批次=P2 · 冻结=False · 证据=空
### [g-thm] COUI 外观与主题定制（分组）
- g-t1 浅色 / 深色 / 跟随系统 + 纯黑 OLED 背景 · 单选 · 状态=缺失 · 批次=P2 · 冻结=False · 证据=空
- g-t2 Monet 动态取色 · 5 调色盘 · 8 强调色 · 玻璃模糊 · 单选 · 状态=缺失 · 批次=P2 · 冻结=False · 证据=空
### [g-ops] 数据、快捷入口与诊断（分组）
- g-o1 配置 JSON 导出 / 导入备份 · 动作 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/apps/LauncherAppRepository.kt:25
- g-o2 日志等级 + 8MB 循环上限 + 一键打包导出 · 动作 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ParallelZoomPlanner.kt:2
- g-o3 控制中心快捷磁贴 / 隐藏桌面图标 · 开关 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:7
- g-o4 更新检查（同签名覆盖）/ 关于 / GPL-3.0 许可 · 动作 · 状态=已有实现（待核） · 批次=P2 · 冻结=False · 证据=app/src/main/kotlin/io/github/mangi/flymefreeform/platform/coloros/ColorOsAllAppsWindow.kt:309
