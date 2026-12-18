# 内网密码填充

面向内网站点的本地密码管理器。桌面端保管加密保险库；浏览器扩展在用户点击工具栏或登录框旁图标后，按当前页 host 与凭据站点精确匹配后填充、复制，并可增删改凭据。

本仓库包含 **Kotlin Multiplatform + Compose Multiplatform 桌面应用**（解锁、凭据 CRUD、加密导入导出、Native Messaging / 本机回环桥接）以及 **Chrome / Edge / Firefox 扩展**。扩展只在用户点击后填充或改写凭据（不在页面加载时自动填入）。协议见 [`docs/ipc-bridge.md`](docs/ipc-bridge.md) 与 [`ipc/native-messaging-protocol.json`](ipc/native-messaging-protocol.json)。安装、注册宿主和加载扩展见 [`docs/install.md`](docs/install.md)。

## 环境

- JDK 17 或更高（本项目使用 JVM 17 toolchain）
- 不需要预先安装 Gradle：使用仓库里的 Gradle Wrapper（Gradle 8.14.5）
- 运行桌面窗口需要图形界面；无头环境只能编译和跑测试，不能弹出窗口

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

为当前系统打安装包（需要 JDK 17+ 的 `jpackage`；Linux 打 `.deb` 还需要 `fakeroot`）：

```bash
./gradlew :desktopApp:packageInstallBundle
```

Windows 使用 `gradlew.bat :desktopApp:packageInstallBundle`。产物在 `desktopApp/build/compose/binaries/`：Linux 为 `.deb` 与 zip，Windows 为 `.msi` 与 zip。macOS 的 DMG 需在 Mac 上构建。安装包内含打包后的 Native Messaging 宿主、注册脚本和扩展目录。最终用户步骤见 [`docs/install.md`](docs/install.md)。

## 保险库文件

解锁后凭据写入本机应用数据目录中的 `vault.ipvault`：

| 系统 | 默认路径 |
| --- | --- |
| Windows | `%APPDATA%\IntranetPasswordAutofill\vault.ipvault` |
| macOS | `~/Library/Application Support/IntranetPasswordAutofill/vault.ipvault` |
| Linux | `$XDG_DATA_HOME/intranet-password-autofill/vault.ipvault`，未设置时为 `~/.local/share/intranet-password-autofill/vault.ipvault` |

可用环境变量 `INTRANETPASS_DATA_DIR` 覆盖目录，便于测试。同一目录在桌面应用运行期间还会写入配对文件 `bridge.json`。

文件是 JSON 信封：明文只含格式、KDF 参数和盐；凭据在 AES-256-GCM 密文中。每次写入使用新的 12 字节 nonce。

## 密钥派生

- **非空主密码**：Argon2id（RFC 9106，BouncyCastle），默认 `memory=19456 KiB`、`iterations=2`、`parallelism=1`，每库独立 16 字节盐，输出 32 字节密钥。
- **空主密码**：独立路径 `empty-master-v1`。Argon2id 的输入是公开常量 `intranetpass.empty-master-password.v1`，不是把空字符串当普通密码。解锁界面仍要求二次确认。空主密码只能防止随手打开文件，不能防止能读取本机文件的人。

## 导入 / 导出

- **加密备份**（`.ipbak`）：与保险库相同的 AES-GCM 信封。解锁后可导出；导入时先尝试当前主密码，失败后再询问备份主密码。导入成功后用当前保险库主密码写回本机文件。
- **明文 JSON**：仅解锁后可选。文件带 `plaintext: true` 和中文警告，包含全部密码。导入会替换当前凭据。

## Host 匹配与扩展桥接

- 凭据按规范化后的精确 host 匹配当前页。`portal.intranet.local` 不会匹配 `app.portal.intranet.local`。通配符无效。
- 桌面应用启动后在 `127.0.0.1` 打开回环 RPC，并把端口与配对令牌写入 `bridge.json`。
- 浏览器通过 Native Messaging 宿主 `com.mmsuo.intranetpass` 查询解锁状态，并按当前 host 取回匹配的用户名和密码。
- 保险库锁定时，凭据查询返回 `LOCKED`，响应中不含密码。桥接不访问外网。

Native Messaging 与桌面应用共用同一入口：Windows 清单指向 `IntranetPasswordAutofill.exe`；Linux / macOS 指向短跳板再 `exec` 同一程序 `--native-messaging`。每次启动桌面应用会自动注册。备用：

- 完整设置 → **浏览器** 页手动注册
- 安装目录脚本或 `--register-native-host`

开发环境：

```bash
./gradlew :desktopApp:prepareNativeHost
./scripts/register-native-host.sh
```

注册路径、请求字段和错误码见 [`docs/ipc-bridge.md`](docs/ipc-bridge.md)。

浏览器扩展目录：

- Chrome / Edge：`extensions/chromium/`（安装包内同样有这份目录）
- Firefox：`extensions/firefox/`

在 Edge 中加载：打开 `edge://extensions`，启用开发人员模式，选择 **加载解压缩的扩展**，指向 `extensions/chromium`。完整安装与填充步骤见 [`docs/install.md`](docs/install.md)。

默认扩展 ID 未改：Chrome / Edge `gnknchkoacddibpoppnalfhlbnlbhaon`，Firefox `intranetpass@mmsuo`。

`extension-stub/` 仍只用于确认 Native Messaging 能 ping 通。正式填充扩展走同一桌面入口：background 用 `connectNative` 长连接，并在首次 `getStatus` 后优先走本机回环 HTTP（pairing 由状态响应下发，不读 `bridge.json`）。未注册或桌面未运行时无法取凭据。

## 模块与包结构

| 路径 | 用途 |
| --- | --- |
| `shared/` | 共享 KMP 模块：领域模型、加密、保险库、IPC 协议与 Compose UI |
| `desktopApp/` | 桌面入口（含 `--native-messaging` / 浏览器 origin 模式）、窗口、打包配置 |
| `shared/.../vault` | 保险库会话、落盘存储与凭据模型 |
| `shared/.../crypto` | Argon2id + AES-GCM |
| `shared/.../whitelist` | host 规范化（精确匹配，无通配） |
| `shared/.../ipc` | 桥接协议、请求处理、回环服务与 Native Messaging 帧 |
| `shared/.../ui/unlock` | 解锁界面，支持空主密码并给出风险确认 |
| `shared/.../ui/credentials` | 凭据列表与增删改 |
| `shared/.../ui/importexport` | 加密备份与明文 JSON |
| `desktopApp/.../ipc` | 启动回环桥接，并提供 Native Messaging 宿主入口 |
| `scripts/` | 当前用户级 Native Messaging 注册 / 卸载脚本，安装包会复制一份 |
| `docs/install.md` | 桌面安装、宿主注册、扩展加载与点击填充 |
| `extensions/chromium/` | Chrome / Edge Manifest V3 填充扩展 |
| `extensions/firefox/` | Firefox 填充扩展 |
| `extension-stub/` | 仅 ping 宿主的清单 ID stub |

## 本阶段行为

- 启动后先解锁；没有保险库时，首次解锁会创建文件。主密码可为空，空密码需二次确认。
- 解锁后可增删改凭据，写入加密保险库。
- 锁定或关闭窗口后，再次用同一主密码解锁可恢复数据。
- 导入导出已接通。
- 桌面应用运行时启动回环桥接；浏览器注册 Native Messaging 宿主后，可由宿主转发 ping 和凭据查询。
- 安装包内的宿主使用自带运行时。桌面应用每次启动会自动为当前用户注册；完整设置 **浏览器** 页、安装目录脚本和应用启动参数仍可作为备用。
- 点击 Chrome / Edge / Firefox 工具栏图标或登录框旁图标后，仅在已解锁时填充 / 复制匹配凭据，并可添加、编辑、删除（删除需确认）。页面加载不会填充；保险库锁定时扩展无明文。

## 验证建议

```bash
./gradlew :shared:jvmTest
INTRANETPASS_DATA_DIR=/tmp/intranet-pass-verify ./gradlew :desktopApp:run
```

1. 用非空主密码创建保险库，保存一条凭据，锁定后再解锁，确认凭据仍在。
2. 退出应用再启动，确认同一主密码能恢复；错误密码不能解锁。
3. 另建空主密码保险库（可换一个 `INTRANETPASS_DATA_DIR`），确认警告对话框，并确认文件头含 `empty-master-v1`。
4. 导出加密备份，清空或换目录后解锁并导入，确认凭据恢复。
5. 导出明文 JSON，确认文件标明明文且包含密码；再导入应写回加密保险库。
6. 启动桌面应用后确认数据目录出现 `bridge.json`，底栏显示回环端口。锁定保险库后，凭据查询应失败。
7. 按 [`docs/install.md`](docs/install.md) 安装、注册宿主并加载扩展。已保存凭据的登录页点击框旁或工具栏图标后应填入用户名和密码；也可在扩展内增删改。锁定或无匹配凭据时应提示且不填充。
