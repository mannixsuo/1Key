# 内网密码填充

面向内网站点的本地密码管理器。桌面端保管保险库和白名单；浏览器扩展在用户点击图标后，仅在白名单 host 上填充用户名和密码。

本仓库当前是 **Kotlin Multiplatform + Compose Multiplatform 桌面骨架**，可在 Windows、macOS、Linux 上用 Gradle 打开、编译和运行。保险库加密、浏览器扩展和自动填充逻辑不在本阶段。

## 环境

- JDK 17 或更高（本骨架使用 JVM 21 toolchain）
- 不需要预先安装 Gradle：使用仓库里的 Gradle Wrapper（Gradle 8.14.5）
- 运行桌面窗口需要图形界面；无头环境只能编译，不能弹出窗口

## 用 IDE 打开

1. 安装 IntelliJ IDEA 或 Android Studio，并启用 Kotlin / Compose Multiplatform 支持。
2. 选择 **Open**，打开本仓库根目录（包含 `settings.gradle.kts`）。
3. 等待 Gradle 同步完成。

## 命令行

在仓库根目录执行。

编译：

```bash
./gradlew :shared:compileKotlinJvm :desktopApp:compileKotlinJvm
```

测试：

```bash
./gradlew :shared:jvmTest
```

运行桌面应用：

```bash
./gradlew :desktopApp:run
```

Windows 请改用：

```bat
gradlew.bat :desktopApp:run
```

为当前系统打可分发包（需要 JDK 17+ 的 `jpackage`）：

```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
```

产物目录：`desktopApp/build/compose/binaries/`。

## 模块与包结构

| 路径 | 用途 |
| --- | --- |
| `shared/` | 共享 KMP 模块：领域模型、白名单、IPC 消息形状、Compose UI |
| `desktopApp/` | 桌面入口、窗口、Native Messaging / loopback 宿主占位、打包配置 |
| `shared/.../vault` | 保险库会话与凭据模型 |
| `shared/.../crypto` | 加密边界；当前是骨架实现，不落盘、不做真实加密 |
| `shared/.../whitelist` | 域名白名单与 host 规范化 |
| `shared/.../ipc` | Native Messaging 请求/响应形状与桥接状态 |
| `shared/.../ui/unlock` | 解锁界面，支持空主密码并给出风险确认 |
| `shared/.../ui/credentials` | 凭据列表与新增 |
| `shared/.../ui/whitelist` | 白名单维护 |
| `shared/.../ui/importexport` | 导入 / 导出占位 |
| `desktopApp/.../ipc` | Native Messaging host 与 localhost 回退桥占位 |

## 本阶段行为

- 启动后先解锁；主密码可为空，空密码需二次确认。
- 解锁后可在内存中增删凭据和白名单。
- 关闭窗口后数据丢失。
- 导入导出、加密保险库、Native Messaging 尚未接通。

## 后续

1. 本地加密保险库（AES-GCM，主密码经 Argon2id 派生；空主密码走独立路径）。
2. 白名单与扩展通信（优先 Native Messaging，回退 localhost + 一次性配对令牌）。
3. Chrome / Edge MV3 与 Firefox 扩展：点击图标后填充用户名和密码。
4. 安装包与各浏览器加载说明。
