# 热更新接口（开发中，未启用）

状态：Tinker 运行时依赖已加入，**仅声明接口，尚未初始化、未下载补丁、未加载补丁**。

## 当前已加入

- `app/build.gradle`：`com.tencent.tinker:tinker-android-lib:1.9.15.5`
- `app/src/main/java/com/tanukimao/top/hotfix/HotfixManager.java`
  - `isInitialized()`
  - `applyPatch(Context, String)`
  - `cleanPatch(Context)`
  - `isPatchLoaded(Context)`
  - `currentPatchVersion(Context)`

宿主目前没有任何代码引用 `HotfixManager`，也没有 Tinker 的 `ApplicationLike` / `TinkerApplication` 初始化。Tinker 依赖自带的 Manifest service 会由 Manifest merger 带入，但没有调用时不会执行热更新。

## 后续调试时需要补齐

1. Tinker `ApplicationLike` / `TinkerApplication` 宿主初始化，以及 `TinkerInstaller.install(...)`。
2. Tinker Gradle 插件或 CLI 的补丁生成配置（生成补丁文件，而不是把任意 dex 直接当补丁）。
3. 先下载到 App 私有目录、验签、校验 SHA-256、校验基础版本，再调用 `HotfixManager.applyPatch(...)`。
4. 冷启动加载结果回调、成功标记、回滚/清理和版本展示。
5. 调试完成前，以上步骤都不接入正常业务流程。

## 已知边界

- Tinker 不能更新 Manifest 中新增的权限、Activity、Service 等组件。
- 当前 targetSdk 34、minSdk 21，需在调试阶段实测 Android 版本兼容性。
- 引入 Tinker 后 debug APK 会明显增大，并出现多 dex；后续若需要减小包体再评估裁剪或改为自研模块接口。
- 所有补丁的签名私钥必须留在离线构建环境，不能写进 App 或 OSS 的静态清单。
