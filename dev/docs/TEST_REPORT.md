# simple tea 0.0.1beta 验证记录

> 说明：本记录是 0.0.1beta（包名 `com.teatimer.local`）的历史验证结果。当前发布身份为 It's Ok Tea / `com.tanukimao.top` / 0.1.1，使用新的 release 签名（RSA 4096，v1+v2+v3）。

验证 / 封包日期：2026-12-23  
版本：`0.0.1beta`（`versionCode 1`）  
包名：`com.teatimer.local`

## 最终交付包

- `dist/simpletea20261223_universal_beta.apk`（598,272 字节）
- `dist/simpletea20261223_source_beta.zip`
- `dist/SHA256SUMS.txt`

APK SHA-256：

```
B3C1A64FE4C1BCB9522DC11E40F548F5AF9946363F35406D1A15527EC1B33D1D
```

APK 校验结果：

- `aapt dump badging`：包名 `com.teatimer.local`、`versionCode 1`、`versionName 0.0.1beta`、`minSdk 21`、`targetSdk 34`、应用名 `simple tea`、启动 Activity `com.teatimer.local.MainActivity`。
- `zipalign -c -v 4`：验证通过。
- `apksigner verify --verbose --print-certs`：v1（JAR）与 v2 签名方案验证通过；单个签名者，证书 `CN=TeaTimer Local Debug, O=TeaTimer Local, C=CN`，证书 SHA-256 为 `b6bf674428d60200e8aa62ceeb25cd2e190a2499827d37cbe989144f1b18faf3`。
- 该签名来自仓库公开的测试 keystore，只适合内部试用，不是生产发布密钥。

## 构建检查

- 环境：JDK 21.0.13.1+2、Gradle 8.9 Wrapper、AGP 8.7.3、Android SDK Platform 34、Build-Tools 36.0.0。
- `assembleDebug`：BUILD SUCCESSFUL。
- `assembleRelease`：BUILD SUCCESSFUL，release 输出即上面的交付 APK。
- `lintDebug`：163 条 lint issue，**0 error**。
- 本轮最终源码没有改动 `versionName` / `versionCode`。

## 最终 release 双机回归

环境：两台 Android 5.0.2（API 21）模拟器，分别为 x86 与 x86_64；安装的是上面的 release APK。
两台模拟器的局域网 UDP 经宿主机 UDP hub 转发，验证 release 的局域网路径；测试后已停止 hub 和模拟器端口转发。

已验证：

1. **release 安装与启动**：两台设备的包名、版本正确；启动主界面及 `TimerService` 后无 `FATAL EXCEPTION`。
2. **活动检查发现**：两台设备开启局域网、启动服务后，界面显示「已发现 1 台设备，自动同步中」；从主机 hub 日志看到双方周期状态快照；一台设备原有 4 条报废提醒，另一台同步后显示 4 条。
3. **同步设置菜单**：活动设备用复选框直接列在菜单内，显示设备名、ID 短码、MAC；底部直接列出局域网黑名单；「活动检查（秒）」与输入框、应用按钮同一行。
4. **设置同步接受**：一台设备选择活动设备，打开「同步设置 · 选择大类（1 台设备）」，仅勾选「浮窗倒计时」并发送；另一台弹出设置同步请求窗，显示发送设备、MAC、类别。点「接受并覆盖」后，hub 日志依次观察到 request / accept / payload / result；接收端 `big_timer_scale` 从 `80` 变为发送端的 `100`，未选的 `ball_hide_seconds` 保持 `60`，未被覆盖。
5. **拉黑与底部列表**：再次发送设置同步请求，接收端点「拉黑并拒绝」后，`lan_settings_guard.xml` 写入发送设备 ID；重开同步设置菜单后，设备直接以可点击行显示在底部黑名单中，同时发送设备也仍会因活动检查广播而出现在上方活动设备列表。点击黑名单行后 `blocked_settings_devices` 变为 `[]`，行消失并弹出移出提示，没有额外三级菜单。

早前开发阶段在同一组两台 API 21 模拟器（通过宿主机 UDP 中继）上还验证过：状态快照压缩同步、活动检查间隔改为 1 秒与改回 60 秒、连续 3 个周期无包判离线、状态变化立即广播、多点广播地址选择，以及多选设备（两个模拟对端）后选择大类并发送的界面流程；`dist` 中的 APK 为当前 release 构建。

## 尚未覆盖 / 交付限制

- 没有在两台实体 Android 设备或真实 Wi-Fi 路由器上复测；本轮双机验证是 API 21 模拟器 + 宿主机 UDP hub。
- 未覆盖 Android 6—15 真机、厂商 ROM、不同 Wi-Fi / 路由器之间的兼容性。
- 未在带中文系统 TTS 的真机上复测语音；本地打包的提示音 / 语音资源文件及代码路径已包含在 APK 中。
- release 使用公开的测试签名；若作为正式产品长期分发，应改用私有 release keystore（更换签名需要先卸载旧版）。
- 本轮最终 release 的接受、回执、拉黑与移除使用一台在线对端完成；真实双对端同时接受/回执没有单独计时记录。早前模拟两个对端的过程只验证到发送请求阶段。

## 其他已实现功能（开发阶段回归摘要）

- 物料目录 CRUD、重名拦截、滑块与数字输入边界、一级菜单显示。
- 预制计时、报废提醒、提前提醒时间、循环播报、校准实际到期时间、同名编号、关联删除。
- 悬浮球显示/隐藏、拖动、常驻任务面板、大倒计时与任务栏窗口复用。
- 设置同步类别过滤、接收确认窗、拒绝 / 拉黑并拒绝 / 接受并覆盖、设置结果回执。
- 局域网开关、活动检查 1—3600 秒、立即同步计时与提醒回应计数。

完整界面约定见 `docs/SETTINGS_UI_PATTERN.md`，局域网功能说明见项目 `README.md`。
