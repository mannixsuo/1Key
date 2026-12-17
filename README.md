# 内网密码填充

面向内网站点的本地密码管理器。桌面端保管保险库和白名单；浏览器扩展在用户点击图标后，仅在白名单 host 上填充用户名和密码。

本仓库当前包含 **Kotlin Multiplatform + Compose Multiplatform 桌面应用**：解锁、凭据 CRUD、白名单维护、加密保险库导入导出，以及给扩展用的 Native Messaging / 本机回环桥接。浏览器扩展的字段检测和填充仍留给下一阶段。协议见 [`docs/ipc-bridge.md`](docs/ipc-bridge.md) 与 [`ipc/native-messaging-protocol.json`](ipc/native-messaging-protocol.json)。

## 环境

- JDK 17 或更高（本项目使用 JVM 21 toolchain）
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

为当前系统打可分发包（需要 JDK 17+ 的 `jpackage`）：

```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
```

产物目录：`desktopApp/build/compose/binaries/`。

## 保险库文件

解锁后凭据和白名单写入本机应用数据目录中的 `vault.ipvault`：

| 系统 | 默认路径 |
| --- | --- |
| Windows | `%APPDATA%\IntranetPasswordAutofill\vault.ipvault` |
| macOS | `~/Library/Application Support/IntranetPasswordAutofill/vault.ipvault` |
| Linux | `$XDG_DATA_HOME/intranet-password-autofill/vault.ipvault`，未设置时为 `~/.local/share/intranet-password-autofill/vault.ipvault` |

可用环境变量 `INTRANETPASS_DATA_DIR` 覆盖目录，便于测试。同一目录在桌面应用运行期间还会写入配对文件 `bridge.json`。

文件是 JSON 信封：明文只含格式、KDF 参数和盐；凭据与白名单在 AES-256-GCM 密文中。每次写入使用新的 12 字节 nonce。

## 密钥派生

- **非空主密码**：Argon2id（RFC 9106，BouncyCastle），默认 `memory=19456 KiB`、`iterations=2`、`parallelism=1`，每库独立 16 字节盐，输出 32 字节密钥。
- **空主密码**：独立路径 `empty-master-v1`。Argon2id 的输入是公开常量 `intranetpass.empty-master-password.v1`，不是把空字符串当普通密码。解锁界面仍要求二次确认。空主密码只能防止随手打开文件，不能防止能读取本机文件的人。

## 导入 / 导出

- **加密备份**（`.ipbak`）：与保险库相同的 AES-GCM 信封。解锁后可导出；导入时先尝试当前主密码，失败后再询问备份主密码。导入成功后用当前保险库主密码写回本机文件。
- **明文 JSON**：仅解锁后可选。文件带 `plaintext: true` 和中文警告，包含全部密码。导入会替换当前凭据和白名单。

## 白名单与扩展桥接

- 白名单只保存规范化后的精确 host。`portal.intranet.local` 不会匹配 `app.portal.intranet.local`。通配符会被拒绝。
- 桌面应用启动后在 `127.0.0.1` 打开回环 RPC，并把端口与配对令牌写入 `bridge.json`。
- 浏览器通过 Native Messaging 宿主 `com.mmsuo.intranetpass` 查询解锁状态、白名单，并在白名单 host 上取回用户名和密码。
- 保险库锁定时，凭据查询返回 `LOCKED`，响应中不含密码。桥接不访问外网。

生成宿主包装脚本并注册到当前用户：

```bash
./gradlew :desktopApp:prepareNativeHost
./scripts/register-native-host.sh
```

Windows：

```bat
gradlew.bat :desktopApp:prepareNativeHost
powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
```

注册路径、请求字段和错误码见 [`docs/ipc-bridge.md`](docs/ipc-bridge.md)。`extension-stub/` 只用于确认 Native Messaging 能 ping 通，不含填充逻辑。

扩展也可在 Native Messaging 不可用时，读取 `bridge.json` 后直接 `POST http://127.0.0.1:<port>/v1/rpc`，并带上配对令牌。

## 模块与包结构

| 路径 | 用途 |
| --- | --- |
| `shared/` | 共享 KMP 模块：领域模型、加密、保险库、白名单、IPC 协议与 Compose UI |
| `desktopApp/` | 桌面入口、窗口、Native Messaging 宿主入口、打包配置 |
| `shared/.../vault` | 保险库会话、落盘存储与凭据模型 |
| `shared/.../crypto` | Argon2id + AES-GCM |
| `shared/.../whitelist` | 域名白名单与 host 规范化 |
| `shared/.../ipc` | 桥接协议、请求处理、回环服务与 Native Messaging 帧 |
| `shared/.../ui/unlock` | 解锁界面，支持空主密码并给出风险确认 |
| `shared/.../ui/credentials` | 凭据列表与增删改 |
| `shared/.../ui/whitelist` | 白名单维护 |
| `shared/.../ui/importexport` | 加密备份与明文 JSON |
| `desktopApp/.../ipc` | 启动回环桥接，并提供 Native Messaging 宿主入口 |
| `scripts/` | 当前用户级 Native Messaging 注册 / 卸载脚本 |
| `extension-stub/` | 下一阶段扩展可复用的清单 ID 与 ping stub |

## 本阶段行为

- 启动后先解锁；没有保险库时，首次解锁会创建文件。主密码可为空，空密码需二次确认。
- 解锁后可增删改凭据和白名单，写入加密保险库。
- 锁定或关闭窗口后，再次用同一主密码解锁可恢复数据。
- 导入导出已接通。
- 桌面应用运行时启动回环桥接；浏览器注册 Native Messaging 宿主后，可由宿主转发 ping、白名单检查和凭据查询。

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

## 后续

1. Chrome / Edge MV3 与 Firefox 扩展：点击图标后填充用户名和密码。
2. 安装包与各浏览器加载说明。
